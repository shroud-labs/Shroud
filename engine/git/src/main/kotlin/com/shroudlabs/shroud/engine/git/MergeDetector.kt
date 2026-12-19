package com.shroudlabs.shroud.engine.git

import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevCommit
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.revwalk.filter.RevFilter
import org.eclipse.jgit.treewalk.TreeWalk

/**
 * Squash and rebase merges leave no ancestry, so a branch also counts as merged when every file it
 * changed since the merge base has the branch's content on the base branch.
 */
internal object MergeDetector {
    fun contentReached(repo: Repository, tip: RevCommit, base: RevCommit): Boolean {
        val mergeBase = RevWalk(repo).use { walk ->
            walk.revFilter = RevFilter.MERGE_BASE
            walk.markStart(walk.parseCommit(tip))
            walk.markStart(walk.parseCommit(base))
            walk.next()
        } ?: return false
        val changed = changedPaths(repo, mergeBase, tip)
        if (changed.isEmpty()) return false
        return changed.all { blobAt(repo, base, it) == blobAt(repo, tip, it) }
    }

    private fun changedPaths(repo: Repository, from: RevCommit, to: RevCommit): List<String> =
        TreeWalk(repo).use { walk ->
            walk.isRecursive = true
            walk.addTree(repo.parseCommit(from).tree)
            walk.addTree(repo.parseCommit(to).tree)
            buildList {
                while (walk.next()) {
                    if (walk.getObjectId(0) != walk.getObjectId(1) || walk.getRawMode(0) != walk.getRawMode(1)) {
                        add(walk.pathString)
                    }
                }
            }
        }

    private fun blobAt(repo: Repository, commit: RevCommit, path: String): ObjectId? =
        TreeWalk.forPath(repo, path, repo.parseCommit(commit).tree)?.use { it.getObjectId(0) }
}
