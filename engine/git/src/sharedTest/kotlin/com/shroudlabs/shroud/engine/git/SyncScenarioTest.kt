package com.shroudlabs.shroud.engine.git

import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.CommitResult
import com.shroudlabs.shroud.core.domain.Divergence
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.MergeResolution
import com.shroudlabs.shroud.core.domain.MergeResult
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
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

/** History, go back, and taking in what someone else published, against a throwaway bare remote. */
class SyncScenarioTest {
    private val root: File = Files.createTempDirectory("git-sync").toFile()
    private val remoteDir = File(root, "remote.git")
    private val clock = object : Clock {
        override fun now() = Instant.parse("2026-12-19T10:00:00Z")
    }
    private val git = JGitRepository(
        checkouts = { File(root, "projects/${it.value}/checkout") },
        tokens = GitHubTokenSource { null },
        identity = CommitIdentity("test-bot", "1+test-bot@users.noreply.github.com"),
        clock = clock,
        zone = ZoneOffset.UTC,
        remoteUrl = { remoteDir.toURI().toString() },
        rules = SecretRules.bundled(),
        ioDispatcher = Dispatchers.IO,
    )
    private val project = Project(
        id = ProjectId("me"),
        name = "Sync",
        repo = RepoRef("someone", "sync"),
        origin = ProjectOrigin.Template,
        defaultBranch = "main",
        createdAt = clock.now(),
        lastGoodCommit = null,
    )
    private val checkout = File(root, "projects/me/checkout")

    private fun File.write(path: String, text: String) = File(this, path).apply { parentFile?.mkdirs() }.writeText(text)

    private fun File.read(path: String) = File(this, path).readText()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** Remote main has Title.kt; the user is on a session branch with nothing of their own yet. */
    private suspend fun setUp() {
        Git.init().setBare(true).setInitialBranch("main").setDirectory(remoteDir).call().close()
        checkout.write("Title.kt", "val title = \"Hello\"\nval color = \"black\"\n")
        assertIs<CommitResult.Committed>(git.initialize(project, "Create app"))
        git.push(project.id)
        git.startSession(project.id, "changes")
    }

    /** Someone else changes the title on main. */
    private fun publishTheirChange(path: String = "Title.kt", text: String = "val title = \"Ahoj\"\nval color = \"black\"\n") =
        Git.cloneRepository().setURI(remoteDir.toURI().toString()).setDirectory(File(root, "them")).call().use { them ->
            File(root, "them").write(path, text)
            them.add().addFilepattern(".").call()
            them.commit().setMessage("Their change").setAuthor("them", "t@example.com").setCommitter("them", "t@example.com").call()
            them.push().call()
        }

    private suspend fun commitMine(text: String = "val title = \"Hi\"\nval color = \"black\"\n"): CommitId {
        checkout.write("Title.kt", text)
        return assertIs<CommitResult.Committed>(git.commit(project.id, "My change")).commit
    }

    private suspend fun fetchAndExpectDiverged() {
        git.fetch(project.id)
        assertIs<RemoteStatus.Diverged>(git.defaultBranchStatus(project.id))
    }

    @Test
    fun historyMarksPublishedCommitsAndGoBacks() = runBlocking<Unit> {
        setUp()
        val mine = commitMine()
        val revert = assertIs<RevertResult.Reverted>(git.revert(project.id, mine))

        val history = git.history(project.id, limit = 10)

        assertEquals(listOf(revert.commit, mine), history.take(2).map { it.commit })
        assertEquals(mine, history[0].undoes)
        assertEquals(listOf(false, false, true), history.map { it.published })
        assertTrue(history.last().isRoot)
        assertEquals("Create app", history.last().subject)
    }

    @Test
    fun diffShowsUncommittedEditsAndNewFiles() = runBlocking<Unit> {
        setUp()
        assertEquals("", git.diff(project.id, maxChars = 10_000))
        checkout.write("Title.kt", "val title = \"Hi\"\nval color = \"black\"\n")
        checkout.write("New.kt", "val added = 1\n")

        val diff = git.diff(project.id, maxChars = 10_000)

        assertTrue("-val title = \"Hello\"" in diff && "+val title = \"Hi\"" in diff, diff)
        assertTrue("+++ b/New.kt" in diff && "+val added = 1" in diff, diff)
        assertTrue(git.diff(project.id, maxChars = 20).endsWith("(cut)"))
    }

    @Test
    fun theirChangeFastForwardsWhenTheUserHasNoCommits() = runBlocking<Unit> {
        setUp()
        publishTheirChange()
        git.fetch(project.id)
        assertIs<RemoteStatus.Behind>(git.defaultBranchStatus(project.id))

        assertIs<MergeResult.FastForwarded>(git.mergeDefaultBranch(project.id, MergeResolution.Combine))

        assertEquals("val title = \"Ahoj\"\nval color = \"black\"\n", checkout.read("Title.kt"))
        assertEquals(RemoteStatus.UpToDate, git.defaultBranchStatus(project.id))
        assertIs<MergeResult.UpToDate>(git.mergeDefaultBranch(project.id, MergeResolution.Combine))
    }

    @Test
    fun combineLeavesConflictMarkersUntilCommitted() = runBlocking<Unit> {
        setUp()
        commitMine()
        publishTheirChange()
        fetchAndExpectDiverged()

        val merged = assertIs<MergeResult.Merged>(git.mergeDefaultBranch(project.id, MergeResolution.Combine))

        assertEquals(listOf("Title.kt"), merged.conflicts)
        assertTrue(checkout.read("Title.kt").contains("<<<<<<<"))
        checkout.write("Title.kt", "val title = \"Hi, Ahoj\"\nval color = \"black\"\n")
        val commit = assertIs<CommitResult.Committed>(git.commit(project.id, "Combine")).commit
        Git.open(checkout).use { assertEquals(2, it.repository.parseCommit(it.repository.resolve(commit.value)).parentCount) }
        assertEquals(RemoteStatus.Ahead(2), git.defaultBranchStatus(project.id))
    }

    @Test
    fun divergenceListsEachSidesChangesAndAMarkerIsStillThereDuringTheMerge() = runBlocking<Unit> {
        setUp()
        commitMine()
        publishTheirChange()
        fetchAndExpectDiverged()

        val expected = Divergence(mine = listOf("My change"), theirs = listOf("Their change"))
        assertEquals(expected, git.divergence(project.id, limit = 20))
        git.mergeDefaultBranch(project.id, MergeResolution.Combine)
        // The uncommitted merge doesn't move HEAD, so a retry sees the same sides.
        assertEquals(expected, git.divergence(project.id, limit = 20))
        assertTrue(checkout.read("Title.kt").lines().first() == "<<<<<<< HEAD", checkout.read("Title.kt"))
    }

    @Test
    fun keepMineRecordsTheMergeWithoutTheirFiles() = runBlocking<Unit> {
        setUp()
        commitMine()
        publishTheirChange()
        fetchAndExpectDiverged()

        assertEquals(MergeResult.Merged(emptyList()), git.mergeDefaultBranch(project.id, MergeResolution.KeepMine))

        assertEquals("val title = \"Hi\"\nval color = \"black\"\n", checkout.read("Title.kt"))
        assertIs<CommitResult.Committed>(git.commit(project.id, "Keep mine"))
        assertIs<RemoteStatus.Ahead>(git.defaultBranchStatus(project.id))
    }

    @Test
    fun keepTheirsTakesTheirFiles() = runBlocking<Unit> {
        setUp()
        commitMine()
        publishTheirChange()
        fetchAndExpectDiverged()

        assertEquals(MergeResult.Merged(emptyList()), git.mergeDefaultBranch(project.id, MergeResolution.KeepTheirs))

        assertEquals("val title = \"Ahoj\"\nval color = \"black\"\n", checkout.read("Title.kt"))
        assertIs<CommitResult.Committed>(git.commit(project.id, "Keep theirs"))
        assertIs<RemoteStatus.Ahead>(git.defaultBranchStatus(project.id))
    }

    @Test
    fun discardAbandonsAnUnfinishedMerge() = runBlocking<Unit> {
        setUp()
        val mine = commitMine()
        publishTheirChange()
        fetchAndExpectDiverged()
        git.mergeDefaultBranch(project.id, MergeResolution.Combine)

        git.discardChanges(project.id)

        assertEquals(mine, git.head(project.id))
        assertEquals("val title = \"Hi\"\nval color = \"black\"\n", checkout.read("Title.kt"))
        Git.open(checkout).use { assertTrue(it.repository.readMergeHeads().isNullOrEmpty()) }
        assertIs<CommitResult.NothingToCommit>(git.commit(project.id, "Nothing"))
    }

    @Test
    fun resetToDropsLaterLocalCommits() = runBlocking<Unit> {
        setUp()
        val first = commitMine()
        commitMine("val title = \"Later\"\nval color = \"black\"\n")

        git.resetTo(project.id, first)

        assertEquals(first, git.head(project.id))
        assertEquals("val title = \"Hi\"\nval color = \"black\"\n", checkout.read("Title.kt"))
        assertEquals(2, git.history(project.id, 10).size)
    }
}
