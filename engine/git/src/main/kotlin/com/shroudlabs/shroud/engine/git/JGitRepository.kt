package com.shroudlabs.shroud.engine.git

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.domain.CloneResult
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.Divergence
import com.shroudlabs.shroud.core.domain.FetchResult
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.GitRepository
import com.shroudlabs.shroud.core.domain.HistoryEntry
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.MergeResult
import com.shroudlabs.shroud.core.domain.MergeState
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.PushResult
import com.shroudlabs.shroud.core.domain.RemoteStatus
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.core.domain.RevertResult
import java.io.File
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Clock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.api.ResetCommand
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.PersonIdent
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.URIish

class JGitRepository internal constructor(
    private val checkouts: (ProjectId) -> File,
    private val tokens: GitHubTokenSource,
    private val identity: CommitIdentity,
    private val clock: Clock,
    private val zone: ZoneId,
    private val remoteUrl: (RepoRef) -> String,
    private val rules: SecretRules,
    private val ioDispatcher: CoroutineDispatcher,
) : GitRepository {
    constructor(
        checkouts: (ProjectId) -> File,
        tokens: GitHubTokenSource,
        identity: CommitIdentity,
        clock: Clock,
        ioDispatcher: CoroutineDispatcher,
        remoteUrl: (RepoRef) -> String = ::gitHubUrl,
    ) : this(checkouts, tokens, identity, clock, ZoneId.systemDefault(), remoteUrl, SecretRules.bundled(), ioDispatcher)

    private val log = Logger.withTag("JGitRepository")
    private val scanner = SecretScanner(rules)
    private val locks = ConcurrentHashMap<ProjectId, Mutex>()
    private val remotes = RemoteOps(tokens)

    override suspend fun clone(project: Project): CloneResult = locked(project.id) {
        val repo = requireNotNull(project.repo) { "Only a project with a repo can be cloned" }
        val dir = checkouts(project.id)
        if (dir.list()?.isNotEmpty() == true) return@locked CloneResult.AlreadyExists
        try {
            Git.cloneRepository()
                .setURI(remoteUrl(repo))
                .setDirectory(dir)
                .setBranch(Constants.R_HEADS + project.defaultBranch)
                .setCredentialsProvider(remotes.credentials(repo))
                .call()
                .use { git ->
                    configure(git.repository, project)
                    setRemote(git.repository, repo)
                    CloneResult.Cloned(CommitId(git.repository.resolve(Constants.HEAD).name))
                }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dir.deleteRecursively()
            val failure = e.remoteFailure() ?: throw e
            log.w { "Clone failed: $failure" }
            CloneResult.Failed(failure)
        }
    }

    override suspend fun initialize(project: Project, message: String): CommitResult = locked(project.id) {
        val dir = checkouts(project.id)
        check(dir.isDirectory && !File(dir, Constants.DOT_GIT).exists()) { "Checkout is missing or already a repository" }
        Git.init().setDirectory(dir).setInitialBranch(project.defaultBranch).call().use { git ->
            configure(git.repository, project)
            project.repo?.let { setRemote(git.repository, it) }
            commitAll(git, message)
        }
    }

    override suspend fun connect(projectId: ProjectId, repo: RepoRef, defaultBranch: String) = withGit(projectId) { git ->
        git.repository.config.apply {
            setString(SECTION, null, "defaultBranch", defaultBranch)
            save()
        }
        setRemote(git.repository, repo)
    }

    override suspend fun startSession(projectId: ProjectId, slug: String): String = withGit(projectId) { git ->
        check(git.status().call().isClean) { "Working tree has uncommitted changes" }
        val repo = git.repository
        val default = repo.defaultBranch()
        val start = repo.exactRef(Constants.R_REMOTES + "$REMOTE/$default") ?: repo.exactRef(Constants.R_HEADS + default)
            ?: error("Default branch $default not found")
        val taken = repo.refDatabase.getRefsByPrefix(Constants.R_HEADS + SessionBranch.PREFIX)
            .map { Repository.shortenRefName(it.name) }
            .toSet()
        val today = java.time.Instant.ofEpochMilli(clock.now().toEpochMilliseconds()).atZone(zone).toLocalDate()
        val name = SessionBranch.name(today, slug, taken)
        git.checkout().setCreateBranch(true).setName(name).setStartPoint(start.objectId.name).call()
        name
    }

    override suspend fun currentBranch(projectId: ProjectId): String? = withGit(projectId) { git ->
        git.repository.fullBranch?.takeIf { it.startsWith(Constants.R_HEADS) }?.let(Repository::shortenRefName)
    }

    override suspend fun head(projectId: ProjectId): CommitId? = withGit(projectId) { git ->
        git.repository.resolve(Constants.HEAD)?.let { CommitId(it.name) }
    }

    override suspend fun commit(projectId: ProjectId, message: String): CommitResult = withGit(projectId) { git ->
        commitAll(git, message)
    }

    override suspend fun discardChanges(projectId: ProjectId) = withGit(projectId) { git ->
        git.reset().setMode(ResetCommand.ResetType.HARD).call()
        git.clean().setCleanDirectories(true).call()
        Unit
    }

    override suspend fun fetch(projectId: ProjectId): FetchResult = withGit(projectId) { git ->
        remotes.fetch(git)
    }

    override suspend fun push(projectId: ProjectId, branch: String?): PushResult = withGit(projectId) { git ->
        remotes.push(git, branch)
    }

    override suspend fun revert(projectId: ProjectId, commit: CommitId): RevertResult = withGit(projectId) { git ->
        check(git.status().call().isClean) { "Working tree has uncommitted changes" }
        val repo = git.repository
        val previousHead = repo.resolve(Constants.HEAD).name
        val command = git.revert().include(repo.resolve(commit.value))
        val reverted = command.call()
        if (reverted == null) {
            val conflicts = command.unmergedPaths.orEmpty()
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef(previousHead).call()
            return@withGit RevertResult.Conflict(conflicts)
        }
        // Reverting a commit that removed a secret would add it back.
        val findings = scanner.scanCommit(repo, reverted)
        if (findings.isNotEmpty()) {
            git.reset().setMode(ResetCommand.ResetType.HARD).setRef(previousHead).call()
            return@withGit RevertResult.BlockedBySecrets(findings)
        }
        RevertResult.Reverted(CommitId(reverted.name))
    }

    override suspend fun mergeState(projectId: ProjectId, branch: String): MergeState = withGit(projectId) { git ->
        val repo = git.repository
        val base = repo.resolve(Constants.R_REMOTES + "$REMOTE/${repo.defaultBranch()}") ?: return@withGit MergeState.Open
        val tip = repo.resolve(Constants.R_HEADS + branch) ?: repo.resolve(Constants.R_REMOTES + "$REMOTE/$branch")
            ?: error("Branch $branch not found")
        RevWalk(repo).use { walk ->
            val tipCommit = walk.parseCommit(tip)
            val baseCommit = walk.parseCommit(base)
            when {
                walk.isMergedInto(tipCommit, baseCommit) -> MergeState.Merged
                MergeDetector.contentReached(repo, tipCommit, baseCommit) -> MergeState.Merged
                else -> MergeState.Open
            }
        }
    }

    override suspend fun defaultBranchStatus(projectId: ProjectId): RemoteStatus = withGit(projectId) { git ->
        remotes.defaultBranchStatus(git.repository)
    }

    override suspend fun mergeDefaultBranch(projectId: ProjectId, resolution: MergeResolution): MergeResult =
        withGit(projectId) { git -> SyncOps.mergeDefaultBranch(git, resolution) }

    override suspend fun resetTo(projectId: ProjectId, commit: CommitId) = withGit(projectId) { git ->
        SyncOps.resetTo(git, commit)
    }

    override suspend fun divergence(projectId: ProjectId, limit: Int): Divergence = withGit(projectId) { git ->
        SyncOps.divergence(git.repository, limit)
    }

    override suspend fun history(projectId: ProjectId, limit: Int): List<HistoryEntry> = withGit(projectId) { git ->
        SyncOps.history(git.repository, limit)
    }

    override suspend fun diff(projectId: ProjectId, maxChars: Int): String = withGit(projectId) { git ->
        SyncOps.workingTreeDiff(git, maxChars)
    }

    private fun commitAll(git: Git, message: String): CommitResult {
        val repo = git.repository
        git.add().addFilepattern(".").call()
        git.add().setUpdate(true).addFilepattern(".").call()
        val head = repo.resolve(Constants.HEAD)?.let { id -> RevWalk(repo).use { it.parseCommit(id) } }
        val status = git.status().call()
        // A merge that keeps the user's files changes nothing but still needs its merge commit.
        val merging = !repo.readMergeHeads().isNullOrEmpty()
        if (!merging && status.added.isEmpty() && status.changed.isEmpty() && status.removed.isEmpty()) {
            return CommitResult.NothingToCommit
        }
        val findings = scanner.scanStaged(repo, head)
        if (findings.isNotEmpty()) {
            unstageAll(git, hasHead = head != null)
            log.w { "Commit blocked: ${findings.size} secret finding(s) in ${findings.map { it.path }.distinct()}" }
            return CommitResult.BlockedBySecrets(findings)
        }
        val person = PersonIdent(identity.name, identity.email)
        val commit = git.commit().setMessage(message).setAuthor(person).setCommitter(person).call()
        return CommitResult.Committed(CommitId(commit.name))
    }

    private fun unstageAll(git: Git, hasHead: Boolean) {
        if (hasHead) {
            git.reset().call()
        } else {
            git.repository.lockDirCache().apply {
                clear()
                write()
                commit()
            }
        }
    }

    private fun setRemote(repo: Repository, ref: RepoRef) {
        repo.config.apply {
            setString(SECTION, null, "owner", ref.owner)
            setString(SECTION, null, "repo", ref.name)
            setString("remote", REMOTE, "url", remoteUrl(ref))
            setString("remote", REMOTE, "fetch", "+refs/heads/*:refs/remotes/$REMOTE/*")
            save()
        }
    }

    private fun configure(repo: Repository, project: Project) {
        repo.config.apply {
            setString(SECTION, null, "defaultBranch", project.defaultBranch)
            // Revert commits take their identity from the repo config.
            setString("user", null, "name", identity.name)
            setString("user", null, "email", identity.email)
            setBoolean("core", null, "autocrlf", false)
            save()
        }
    }

    private suspend fun <T> locked(id: ProjectId, block: suspend () -> T): T =
        locks.computeIfAbsent(id) { Mutex() }.withLock { withContext(ioDispatcher) { block() } }

    private suspend fun <T> withGit(id: ProjectId, block: suspend (Git) -> T): T = locked(id) {
        Git.open(checkouts(id)).use { block(it) }
    }

    internal companion object {
        const val REMOTE = Constants.DEFAULT_REMOTE_NAME
        const val SECTION = "shroud"

        fun gitHubUrl(repo: RepoRef): String = URIish("https://github.com/${repo.owner}/${repo.name}.git").toString()

        fun Repository.defaultBranch(): String = config.getString(SECTION, null, "defaultBranch") ?: "main"

        fun Repository.repoRef(): RepoRef? {
            val owner = config.getString(SECTION, null, "owner") ?: return null
            val name = config.getString(SECTION, null, "repo") ?: return null
            return RepoRef(owner, name)
        }
    }
}

/** Who Shroud commits as. Public account data, not a secret. */
data class CommitIdentity(val name: String, val email: String) {
    companion object {
        /** The `shroud-app` GitHub App's bot user (B2); its commits link to the App on GitHub. */
        val ShroudApp = CommitIdentity("shroud-app[bot]", "371554363+shroud-app[bot]@users.noreply.github.com")

        /** The classic-PAT bot account, used only by dev tokens and device tests now. */
        val ShroudBot =CommitIdentity("shroud-bot", "371047319+shroud-bot@users.noreply.github.com")
    }
}
