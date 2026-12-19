package com.shroudlabs.shroud.engine.github

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.domain.BuildStatus
import com.shroudlabs.shroud.core.domain.CloneResult
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.core.domain.PushResult
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.engine.git.CommitIdentity
import com.shroudlabs.shroud.engine.git.JGitRepository
import io.ktor.client.engine.okhttp.OkHttp
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.last
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * End to end against real GitHub in the throwaway repo `shroud-labs/shroud-e3-sandbox`:
 * create + protect the repo, push a session branch, open a PR, wait for CI, read its log, merge.
 *
 * The bot PAT is piped into this test APK's private `files/bot_pat` before the run (never via
 * instrumentation arguments, which end up in logcat) and deleted as soon as it is read.
 * Without it the test is skipped.
 */
@RunWith(AndroidJUnit4::class)
class GitHubScenarioTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val repo = RepoRef("shroud-labs", "shroud-e3-sandbox")

    @Test
    fun opensPullRequestAndReportsCi() = runBlocking {
        val tokenFile = File(context.filesDir, "bot_pat")
        assumeTrue("No bot token provided", tokenFile.exists())
        val token = tokenFile.readText().trim()
        tokenFile.delete()
        val tokens = GitHubTokenSource { token }

        val api = GitHubApi(OkHttp.create(), tokens)
        val repos = GitHubRepos(api)
        val pulls = GitHubPullRequests(api)
        val actions = GitHubActions(api)
        val checkouts = File(context.cacheDir, "e3").apply { deleteRecursively() }
        val git = JGitRepository(
            checkouts = { File(checkouts, it.value).apply { mkdirs() } },
            tokens = tokens,
            identity = CommitIdentity.ShroudBot,
            clock = Clock.System,
            ioDispatcher = Dispatchers.IO,
        )
        val project = Project(
            id = ProjectId("e3"),
            name = "E3 sandbox",
            repo = repo,
            origin = ProjectOrigin.Template,
            defaultBranch = "main",
            createdAt = Clock.System.now(),
            lastGoodCommit = null,
        )

        val created = repos.createInOrg(repo, "Throwaway repo for Shroud's engine:github device test")
        log("create repo: $created")
        if (created is CreateRepoResult.Failed) error("Repo creation failed: ${created.error}")
        // A repo made by hand for this test may still be empty: seed it like a new project.
        val hasMain = api.call(api.api("repos", repo.owner, repo.name, "branches", "main"), token) is GitHubResult.Ok
        if (hasMain) {
            assertIs<CloneResult.Cloned>(git.clone(project))
        } else {
            writeSeed(File(checkouts, "e3").apply { mkdirs() })
            assertIs<CommitResult.Committed>(git.initialize(project, "Seed E3 sandbox"))
            assertIs<PushResult.Pushed>(git.push(project.id))
        }
        assertEquals(GitHubResult.Ok(Unit), repos.protectBranch(repo, "main"))

        val branch = git.startSession(project.id, "e3 device check")
        File(checkouts, "e3/runs/${branch.substringAfterLast('/')}.txt")
            .apply { parentFile!!.mkdirs() }
            .writeText("E3 device run at ${Clock.System.now()}\n")
        val commit = assertIs<CommitResult.Committed>(git.commit(project.id, "Record E3 device run")).commit
        assertIs<PushResult.Pushed>(git.push(project.id))

        val pr = assertIs<GitHubResult.Ok<PullRequest>>(
            pulls.create(repo, head = branch, base = "main", title = "E3 device check", body = "Opened by engine:github's device test."),
        ).value
        log("PR #${pr.number} ${pr.url}")
        assertEquals(commit, pr.headSha)
        assertEquals(pr.number, (pulls.findOpen(repo, branch) as GitHubResult.Ok).value?.number)
        val renamed = assertIs<GitHubResult.Ok<PullRequest>>(
            pulls.update(repo, pr.number, "E3 device check (updated)", "Updated by the device test."),
        ).value
        assertEquals("E3 device check (updated)", renamed.title)

        val finished = withTimeout(8.minutes) {
            actions.watch(repo, commit, interval = 10.seconds).last()
        }
        val run = assertIs<GitHubResult.Ok<*>>(finished).value as com.shroudlabs.shroud.core.domain.BuildRun
        log("CI run ${run.id}: ${run.status} ${run.url}")
        assertEquals(BuildStatus.Succeeded, run.status)

        val job = assertIs<GitHubResult.Ok<List<BuildJob>>>(actions.jobs(repo, run.id)).value.single()
        assertEquals(GitHubRepos.REQUIRED_CHECK, job.name)
        val jobLog = assertIs<GitHubResult.Ok<String>>(actions.jobLog(repo, job.id)).value
        assertTrue(LOG_MARKER in jobLog, "job log lacks the marker")
        log("job log tail: ${jobLog.takeLast(120).replace('\n', ' ')}")

        val merged = pulls.merge(repo, pr.number, commit)
        log("merge: $merged")
        assertIs<MergeResult.Merged>(merged)
        assertTrue((pulls.get(repo, pr.number) as GitHubResult.Ok).value.merged)
    }

    private fun writeSeed(dir: File) {
        File(dir, "README.md").writeText("# shroud-e3-sandbox\n\nThrowaway repo for Shroud's engine:github device test.\n")
        File(dir, ".github/workflows").mkdirs()
        File(dir, ".github/workflows/ci.yml").writeText(
            """
            name: CI
            on:
              pull_request:
              push:
                branches: [main]
            permissions:
              contents: read
            jobs:
              ci-passed:
                name: ${GitHubRepos.REQUIRED_CHECK}
                runs-on: ubuntu-latest
                steps:
                  - run: echo "$LOG_MARKER"
            """.trimIndent() + "\n",
        )
    }

    private fun log(message: String) {
        Log.i("E3", message)
    }

    private companion object {
        const val LOG_MARKER = "shroud-e3-ci-ok"
    }
}
