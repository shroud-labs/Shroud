package com.shroudlabs.shroud.engine.git

import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.FetchResult
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.PushResult
import com.shroudlabs.shroud.core.domain.RemoteStatus
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.engine.git.JGitRepository.Companion.REMOTE
import com.shroudlabs.shroud.engine.git.JGitRepository.Companion.defaultBranch
import com.shroudlabs.shroud.engine.git.JGitRepository.Companion.repoRef
import kotlinx.coroutines.CancellationException
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.lib.AnyObjectId
import org.eclipse.jgit.lib.Constants
import org.eclipse.jgit.lib.ObjectId
import org.eclipse.jgit.lib.Repository
import org.eclipse.jgit.revwalk.RevWalk
import org.eclipse.jgit.transport.CredentialsProvider
import org.eclipse.jgit.transport.RefSpec
import org.eclipse.jgit.transport.RemoteRefUpdate
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider

internal class RemoteOps(private val tokens: GitHubTokenSource) {

    // GitHub accepts any username with a PAT, and x-access-token is the one App installation tokens need.
    // The token never goes into the remote URL or .git/config.
    suspend fun credentials(repo: RepoRef?): CredentialsProvider? =
        repo?.let { tokens.token(it) }?.let { UsernamePasswordCredentialsProvider("x-access-token", it) }

    suspend fun fetch(git: Git): FetchResult {
        try {
            git.fetch()
                .setRemote(REMOTE)
                .setRemoveDeletedRefs(true)
                .setCredentialsProvider(credentials(git.repository.repoRef()))
                .call()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return FetchResult.Failed(e.remoteFailure() ?: throw e)
        }
        return FetchResult.Fetched(status(git.repository))
    }

    suspend fun push(git: Git, branchName: String?): PushResult {
        val repo = git.repository
        val branch = if (branchName != null) {
            Constants.R_HEADS + branchName
        } else {
            repo.fullBranch?.takeIf { it.startsWith(Constants.R_HEADS) } ?: error("HEAD is not on a branch")
        }
        val local = repo.resolve(branch) ?: error("Branch $branch has no commits")
        val fetched = fetch(git)
        if (fetched is FetchResult.Failed) return PushResult.Failed(fetched.reason)
        val remote = repo.resolve(trackingRef(Repository.shortenRefName(branch)))
        if (remote != null && !isAncestor(repo, remote, local)) return PushResult.Rejected(CommitId(remote.name))

        val result = try {
            git.push()
                .setRemote(REMOTE)
                .setRefSpecs(RefSpec("$branch:$branch"))
                .setForce(false)
                .setCredentialsProvider(credentials(repo.repoRef()))
                .call()
                .single()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return PushResult.Failed(e.remoteFailure() ?: throw e)
        }
        val update = result.getRemoteUpdate(branch) ?: error("No push result for $branch")
        return when (update.status) {
            RemoteRefUpdate.Status.OK, RemoteRefUpdate.Status.UP_TO_DATE -> PushResult.Pushed(CommitId(local.name))
            RemoteRefUpdate.Status.REJECTED_NONFASTFORWARD, RemoteRefUpdate.Status.REJECTED_REMOTE_CHANGED -> {
                val advertised = result.getAdvertisedRef(branch)?.objectId ?: ObjectId.zeroId()
                PushResult.Rejected(CommitId(advertised.name))
            }
            else -> throw GitPushException("Push of $branch failed: ${update.status} ${update.message.orEmpty()}")
        }
    }

    private fun status(repo: Repository): RemoteStatus {
        val remote = repo.resolve(trackingRef(repo.branch)) ?: repo.resolve(trackingRef(repo.defaultBranch()))
        return compare(repo, repo.resolve(Constants.HEAD), remote)
    }

    fun defaultBranchStatus(repo: Repository): RemoteStatus =
        compare(repo, repo.resolve(Constants.HEAD), repo.resolve(trackingRef(repo.defaultBranch())))

    private fun compare(repo: Repository, local: ObjectId?, remote: ObjectId?): RemoteStatus {
        return when {
            local == null && remote == null -> RemoteStatus.UpToDate
            local == null -> RemoteStatus.Behind(CommitId(remote!!.name))
            remote == null -> RemoteStatus.Ahead(count(repo, local, null))
            else -> {
                val ahead = count(repo, local, remote)
                val behind = count(repo, remote, local)
                when {
                    ahead == 0 && behind == 0 -> RemoteStatus.UpToDate
                    behind == 0 -> RemoteStatus.Ahead(ahead)
                    ahead == 0 -> RemoteStatus.Behind(CommitId(remote.name))
                    else -> RemoteStatus.Diverged(CommitId(local.name), CommitId(remote.name))
                }
            }
        }
    }

    private fun count(repo: Repository, from: AnyObjectId, excluding: AnyObjectId?): Int = RevWalk(repo).use { walk ->
        walk.markStart(walk.parseCommit(from))
        excluding?.let { walk.markUninteresting(walk.parseCommit(it)) }
        walk.count()
    }

    private fun isAncestor(repo: Repository, ancestor: AnyObjectId, of: AnyObjectId): Boolean = RevWalk(repo).use {
        it.isMergedInto(it.parseCommit(ancestor), it.parseCommit(of))
    }

    private fun trackingRef(branch: String) = Constants.R_REMOTES + "$REMOTE/$branch"
}

/** The remote refused the push for a reason other than a moved branch, e.g. branch protection. */
class GitPushException(message: String) : Exception(message)
