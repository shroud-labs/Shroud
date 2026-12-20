package com.shroudlabs.shroud.engine.git

import com.shroudlabs.shroud.core.domain.CloneResult
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.FetchResult
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.MergeState
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.core.domain.PushResult
import com.shroudlabs.shroud.core.domain.RemoteFailure
import com.shroudlabs.shroud.core.domain.RemoteStatus
import com.shroudlabs.shroud.core.domain.RepoRef
import com.shroudlabs.shroud.core.domain.RevertResult
import java.io.File
import java.nio.file.Files
import java.time.ZoneOffset
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.eclipse.jgit.api.Git
import org.eclipse.jgit.transport.RefSpec

/**
 * End to end against a throwaway bare repository standing in for GitHub. Runs as a JVM unit test
 * and as an instrumented test on a device.
 */
class GitScenarioTest {
    private val root: File = Files.createTempDirectory("git-scenario").toFile()
    private val remoteDir = File(root, "remote.git")
    private val clock = object : Clock {
        override fun now() = Instant.parse("2026-12-19T10:00:00Z")
    }

    private fun repository(remoteUrl: (RepoRef) -> String = { remoteDir.toURI().toString() }) = JGitRepository(
        checkouts = { File(root, "projects/${it.value}/checkout") },
        tokens = GitHubTokenSource { null },
        identity = CommitIdentity("test-bot", "1+test-bot@users.noreply.github.com"),
        clock = clock,
        zone = ZoneOffset.UTC,
        remoteUrl = remoteUrl,
        rules = SecretRules.bundled(),
        ioDispatcher = Dispatchers.IO,
    )

    private fun project(id: String) = Project(
        id = ProjectId(id),
        name = "Scenario",
        repo = RepoRef("shroud-labs", "scenario"),
        origin = ProjectOrigin.Template,
        defaultBranch = "main",
        createdAt = clock.now(),
        lastGoodCommit = null,
    )

    private fun checkout(project: Project) = File(root, "projects/${project.id.value}/checkout")

    private fun File.write(path: String, text: String) = File(this, path).apply { parentFile?.mkdirs() }.writeText(text)

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    @Test
    fun phoneOnlyAppIsConnectedAndPublishedLater(): Unit = runBlocking {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        val git = repository()
        val local = project("local").copy(repo = null)
        checkout(local).write("settings.gradle.kts", "rootProject.name = \"Scenario\"\n")
        assertIs<CommitResult.Committed>(git.initialize(local, "Create app"))
        Git.open(checkout(local)).use { assertTrue(it.repository.config.getSubsections("remote").isEmpty()) }

        // Studio works without a remote: a session branch from the local default branch.
        val session = git.startSession(local.id, "changes")
        checkout(local).write("Greeting.kt", "val greeting = \"Hello\"\n")
        val change = assertIs<CommitResult.Committed>(git.commit(local.id, "Add greeting"))

        git.connect(local.id, RepoRef("someone", "empty"), "main")
        assertIs<PushResult.Pushed>(git.push(local.id, "main"))
        assertEquals(change.commit, assertIs<PushResult.Pushed>(git.push(local.id, session)).commit)
        assertEquals(session, git.currentBranch(local.id))
        Git.open(remoteDir).use { remote ->
            assertEquals(change.commit.value, remote.repository.resolve("refs/heads/$session").name)
            assertTrue(remote.repository.resolve("refs/heads/main") != null)
        }
        assertEquals(RemoteStatus.Ahead(1), git.defaultBranchStatus(local.id))
    }

    @Test
    fun fullSessionAgainstThrowawayRemote() = runBlocking {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        val git = repository()
        val alice = project("alice")
        val bob = project("bob")

        // A freshly bootstrapped checkout becomes a repo and reaches the empty remote.
        checkout(alice).apply {
            write("settings.gradle.kts", "rootProject.name = \"Scenario\"\n")
            write(".gitignore", "local.properties\nbuild/\n")
            write("local.properties", "sdk.dir=/somewhere\n")
        }
        val initial = assertIs<CommitResult.Committed>(git.initialize(alice, "Create app"))
        assertEquals(initial.commit, assertIs<PushResult.Pushed>(git.push(alice.id)).commit)
        assertEquals(RemoteStatus.UpToDate, assertIs<FetchResult.Fetched>(git.fetch(alice.id)).status)

        // Session branch, commit, nothing-to-commit.
        val session = git.startSession(alice.id, "Přidej tlačítko!")
        assertEquals("shroud/20261219-pridej-tlacitko", session)
        assertEquals(session, git.currentBranch(alice.id))
        checkout(alice).write("Greeting.kt", "val greeting = \"Hello\"\n")
        val first = assertIs<CommitResult.Committed>(git.commit(alice.id, "Add greeting"))
        assertIs<CommitResult.NothingToCommit>(git.commit(alice.id, "Again"))
        assertEquals(RemoteStatus.Ahead(1), assertIs<FetchResult.Fetched>(git.fetch(alice.id)).status)

        // The secret scan blocks the commit and stages nothing.
        val fakeKey = "AKIA" + "Q".repeat(16)
        checkout(alice).write("Greeting.kt", "val greeting = \"Hello\"\nval awsKey = \"$fakeKey\"\n")
        checkout(alice).write("keys/release.jks", "binary")
        val blocked = assertIs<CommitResult.BlockedBySecrets>(git.commit(alice.id, "Leak"))
        assertTrue(blocked.findings.any { it.path == "Greeting.kt" && it.line == 2 && it.ruleId == "aws-access-key-id" })
        assertTrue(blocked.findings.any { it.path == "keys/release.jks" && it.line == 0 && it.ruleId == "keystore" })
        assertEquals(first.commit, git.head(alice.id))
        Git.open(checkout(alice)).use { assertTrue(it.status().call().added.isEmpty()) }
        git.discardChanges(alice.id)
        Git.open(checkout(alice)).use { assertTrue(it.status().call().isClean) }

        val pushed = assertIs<PushResult.Pushed>(git.push(alice.id))
        assertEquals(first.commit, pushed.commit)

        // A second device clones, moves the session branch, and Alice's push is rejected, not forced.
        assertIs<CloneResult.Cloned>(git.clone(bob))
        assertIs<CloneResult.AlreadyExists>(git.clone(bob))
        Git.open(checkout(bob)).use { it.checkout().setCreateBranch(true).setName(session).setStartPoint("origin/$session").call() }
        checkout(bob).write("Greeting.kt", "val greeting = \"Ahoj\"\n")
        val bobCommit = assertIs<CommitResult.Committed>(git.commit(bob.id, "Translate greeting"))
        assertIs<PushResult.Pushed>(git.push(bob.id))

        checkout(alice).write("Other.kt", "val other = 1\n")
        assertIs<CommitResult.Committed>(git.commit(alice.id, "Add other"))
        val rejected = assertIs<PushResult.Rejected>(git.push(alice.id))
        assertEquals(bobCommit.commit, rejected.remoteHead)
        assertEquals(bobCommit.commit.value, Git.open(remoteDir).use { it.repository.resolve(session).name })
        assertIs<RemoteStatus.Diverged>(assertIs<FetchResult.Fetched>(git.fetch(alice.id)).status)

        // Revert undoes Bob's commit.
        val reverted = assertIs<RevertResult.Reverted>(git.revert(bob.id, bobCommit.commit))
        assertEquals("val greeting = \"Hello\"\n", File(checkout(bob), "Greeting.kt").readText())
        assertEquals(reverted.commit, git.head(bob.id))

        // Merge detection: open, then fast-forward merge, then squash merge of another branch.
        assertEquals(MergeState.Open, git.mergeState(bob.id, session))
        Git.open(checkout(bob)).use { bobGit ->
            bobGit.push().setRefSpecs(RefSpec("refs/heads/$session:refs/heads/main")).call()
        }
        git.fetch(bob.id)
        assertEquals(MergeState.Merged, git.mergeState(bob.id, session))
        // Alice's extra commit never reached main.
        git.fetch(alice.id)
        assertEquals(MergeState.Open, git.mergeState(alice.id, session))

        val squashSession = git.startSession(alice.id, "Přidej tlačítko")
        assertEquals("shroud/20261219-pridej-tlacitko-2", squashSession)
        checkout(alice).write("Button.kt", "val button = true\n")
        assertIs<CommitResult.Committed>(git.commit(alice.id, "Add button"))
        checkout(alice).write("Button.kt", "val button = false\n")
        assertIs<CommitResult.Committed>(git.commit(alice.id, "Tweak button"))
        git.fetch(alice.id)
        assertEquals(MergeState.Open, git.mergeState(alice.id, squashSession))
        squashOntoMain(File(root, "squasher"), mapOf("Button.kt" to "val button = false\n"))
        git.fetch(alice.id)
        assertEquals(MergeState.Merged, git.mergeState(alice.id, squashSession))
    }

    @Test
    fun unreachableRemoteIsOffline() = runBlocking {
        val git = repository { "https://shroud-offline.invalid/x/y.git" }
        val result = assertIs<CloneResult.Failed>(git.clone(project("offline")))
        assertEquals(RemoteFailure.Offline, result.reason)
        assertTrue(!checkout(project("offline")).exists())
    }

    @Test
    fun missingRemoteIsNotFound() = runBlocking {
        val git = repository { File(root, "nothing-here.git").toURI().toString() }
        assertEquals(RemoteFailure.NotFound, assertIs<CloneResult.Failed>(git.clone(project("missing"))).reason)
    }

    @Test
    fun revertThatRestoresASecretIsBlocked() = runBlocking {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        val git = repository()
        val project = project("revert")
        val fakeToken = "ghp_" + "a1".repeat(18)
        // A secret that got into history some other way, e.g. a commit made outside Shroud.
        Git.init().setDirectory(checkout(project)).setInitialBranch("main").call().use { raw ->
            checkout(project).write("Config.kt", "val token = \"$fakeToken\"\n")
            raw.add().addFilepattern(".").call()
            raw.commit().setMessage("Leak").setAuthor("x", "x@example.com").setCommitter("x", "x@example.com").call()
        }
        checkout(project).write("Config.kt", "val token = System.getenv(\"TOKEN\")\n")
        val removal = assertIs<CommitResult.Committed>(git.commit(project.id, "Remove token"))
        val blocked = assertIs<RevertResult.BlockedBySecrets>(git.revert(project.id, removal.commit))
        assertTrue(blocked.findings.all { it.path == "Config.kt" && it.line == 1 })
        assertTrue(blocked.findings.any { it.ruleId == "github-token" })
        assertEquals(removal.commit, git.head(project.id))
    }

    private fun squashOntoMain(dir: File, files: Map<String, String>): CommitId =
        Git.cloneRepository().setURI(remoteDir.toURI().toString()).setDirectory(dir).call().use { squasher ->
            files.forEach { (path, text) -> dir.write(path, text) }
            squasher.add().addFilepattern(".").call()
            val commit = squasher.commit().setMessage("Squash").setAuthor("gh", "gh@example.com").setCommitter("gh", "gh@example.com").call()
            squasher.push().call()
            CommitId(commit.name)
        }
}
