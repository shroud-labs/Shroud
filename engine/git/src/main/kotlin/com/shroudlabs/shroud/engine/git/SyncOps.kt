package com.shroudlabs.shroud.engine.git

import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.Divergence
import com.shroudlabs.shroud.core.domain.HistoryEntry
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.MergeResult
import com.shroudlabs.shroud.engine.git.JGitRepository.Companion.REMOTE
import com.shroudlabs.shroud.engine.git.JGitRepository.Companion.defaultBranch
import java.io.ByteArrayOutputStream
import kotlin.time.Instant
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.MergeCommand
import org.eclipse.jgit.api.MergeResult.MergeStatus
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.merge.MergeStrategy
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.treewalk.CanonicalTreeParser
import org.eclipse.jgit.treewalk.FileTreeIterator

/** History, merging the published default branch, moving back, and the uncommitted diff. Callers hold the project lock. */
internal object SyncOps {
    // No braces: ART's ICU regex is stricter than the JVM's about them.
    private val revertLine = Regex("This reverts commit ([0-9a-f]+)")

    fun history(repo: Repository, limit: Int): List<HistoryEntry> {
        val head = repo.resolve(Constants.HEAD) ?: return emptyList()
        val published = repo.publishedHead()
        val localOnly = RevWalk(repo).use { walk ->
            walk.markStart(walk.parseCommit(head))
            published?.let { walk.markUninteresting(walk.parseCommit(it)) }
            walk.map { it.name }.toSet()
        }
        return RevWalk(repo).use { walk ->
            walk.markStart(walk.parseCommit(head))
            walk.take(limit).map { commit ->
                HistoryEntry(
                    commit = CommitId(commit.name),
                    subject = commit.shortMessage,
                    committedAt = Instant.fromEpochSeconds(commit.commitTime.toLong()),
                    published = commit.name !in localOnly,
                    undoes = revertLine.find(commit.fullMessage)?.groupValues?.get(1)?.let(::CommitId),
                    isMerge = commit.parentCount > 1,
                    isRoot = commit.parentCount == 0,
                )
            }
        }
    }

    fun divergence(repo: Repository, limit: Int): Divergence {
        val head = repo.resolve(Constants.HEAD) ?: return Divergence(emptyList(), emptyList())
        val published = repo.publishedHead() ?: return Divergence(subjectsOnlyIn(repo, head, null, limit), emptyList())
        return Divergence(
            mine = subjectsOnlyIn(repo, head, published, limit),
            theirs = subjectsOnlyIn(repo, published, head, limit),
        )
    }

    /** Non-merge commits reachable from [tip] but not from [other], newest first. */
    private fun subjectsOnlyIn(repo: Repository, tip: ObjectId, other: ObjectId?, limit: Int): List<String> =
        RevWalk(repo).use { walk ->
            walk.markStart(walk.parseCommit(tip))
            other?.let { walk.markUninteresting(walk.parseCommit(it)) }
            walk.filter { it.parentCount < 2 }.take(limit).map { it.shortMessage }
        }

    fun mergeDefaultBranch(git: Git, resolution: MergeResolution): MergeResult {
        check(git.status().call().isClean) { "Working tree has uncommitted changes" }
        val repo = git.repository
        val remote = repo.publishedHead() ?: return MergeResult.UpToDate
        val head = repo.resolve(Constants.HEAD) ?: error("Branch has no commits")
        val (alreadyIn, canFastForward) = RevWalk(repo).use { walk ->
            val remoteCommit = walk.parseCommit(remote)
            val headCommit = walk.parseCommit(head)
            walk.isMergedInto(remoteCommit, headCommit) to walk.isMergedInto(headCommit, remoteCommit)
        }
        if (alreadyIn) return MergeResult.UpToDate
        if (canFastForward) {
            git.merge().include(remote).setFastForward(MergeCommand.FastForwardMode.FF_ONLY).call()
            return MergeResult.FastForwarded(CommitId(remote.name))
        }
        val strategy = when (resolution) {
            MergeResolution.Combine -> MergeStrategy.RECURSIVE
            MergeResolution.KeepMine -> MergeStrategy.OURS
            MergeResolution.KeepTheirs -> MergeStrategy.THEIRS
        }
        val result = git.merge()
            .include(remote)
            .setStrategy(strategy)
            .setCommit(false)
            .setFastForward(MergeCommand.FastForwardMode.NO_FF)
            .call()
        return when (result.mergeStatus) {
            MergeStatus.MERGED_NOT_COMMITTED -> MergeResult.Merged(emptyList())
            MergeStatus.CONFLICTING -> MergeResult.Merged(result.conflicts.orEmpty().keys.sorted())
            else -> {
                git.reset().setMode(ResetCommand.ResetType.HARD).setRef(head.name).call()
                error("Merge of ${repo.defaultBranch()} failed: ${result.mergeStatus} ${result.failingPaths.orEmpty()}")
            }
        }
    }

    fun resetTo(git: Git, commit: CommitId) {
        val repo = git.repository
        val target = repo.resolve(commit.value) ?: error("Commit ${commit.value} not found")
        val head = repo.resolve(Constants.HEAD) ?: error("Branch has no commits")
        val isAncestor = RevWalk(repo).use { it.isMergedInto(it.parseCommit(target), it.parseCommit(head)) }
        check(isAncestor) { "${commit.value} is not part of the current branch" }
        git.reset().setMode(ResetCommand.ResetType.HARD).setRef(target.name).call()
        git.clean().setCleanDirectories(true).call()
    }

    fun workingTreeDiff(git: Git, maxChars: Int): String {
        val repo = git.repository
        val headTree = repo.resolve("${Constants.HEAD}^{tree}") ?: return ""
        val out = ByteArrayOutputStream()
        repo.newObjectReader().use { reader ->
            git.diff()
                .setOldTree(CanonicalTreeParser().apply { reset(reader, headTree) })
                .setNewTree(FileTreeIterator(repo))
                .setOutputStream(out)
                .call()
        }
        val text = out.toString(Charsets.UTF_8.name())
        return if (text.length <= maxChars) text else text.take(maxChars) + "\n… (cut)"
    }

    private fun Repository.publishedHead(): ObjectId? = resolve(Constants.R_REMOTES + "$REMOTE/${defaultBranch()}")
}
