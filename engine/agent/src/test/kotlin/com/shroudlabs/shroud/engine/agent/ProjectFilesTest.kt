package com.shroudlabs.shroud.engine.agent

import com.shroudlabs.shroud.core.domain.FileChange
import com.shroudlabs.shroud.core.domain.FileChangeKind
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ProjectFilesTest {
    private val base = Files.createTempDirectory("agent").toFile()
    private val root = File(base, "checkout").apply { mkdirs() }
    private val files = ProjectFiles(root)

    @AfterTest
    fun cleanUp() {
        base.deleteRecursively()
    }

    private fun write(path: String, text: String) = File(root, path).apply { parentFile.mkdirs() }.writeText(text)

    @Test
    fun rejectsPathsOutsideTheCheckoutAndForbiddenFolders() {
        File(base, "secret.txt").writeText("x")
        listOf("../secret.txt", "${base.path}/secret.txt", "a/../../secret.txt", ".git/config", "app/build/out.txt", "%2e%2e/secret.txt", "")
            .forEach { assertNull(files.resolve(it), it) }
        assertIs<ProjectFiles.Result.Error>(files.create(".git/hooks/pre-commit", "evil"))
        assertIs<ProjectFiles.Result.Error>(files.view("../secret.txt", null))
    }

    @Test
    fun rejectsSymlinksThatLeaveTheCheckout() {
        Files.createSymbolicLink(File(root, "link").toPath(), base.toPath())
        assertNull(files.resolve("link/secret.txt"))
    }

    @Test
    fun acceptsAbsolutePathsInsideTheCheckout() {
        write("a.kt", "x")
        assertEquals(File(root, "a.kt").canonicalFile, files.resolve("${root.path}/a.kt"))
        assertEquals(File(root, "a.kt").canonicalFile, files.resolve("./a.kt"))
    }

    @Test
    fun viewNumbersLinesAndHonoursTheRange() {
        write("a.kt", "one\ntwo\nthree")
        assertEquals(ProjectFiles.Result.Ok("1\tone\n2\ttwo\n3\tthree"), files.view("a.kt", null))
        assertEquals(ProjectFiles.Result.Ok("2\ttwo\n3\tthree"), files.view("a.kt", listOf(2, -1)))
        assertIs<ProjectFiles.Result.Error>(files.view("a.kt", listOf(5, 6)))
    }

    @Test
    fun viewListsDirectoriesWithoutHiddenFolders() {
        write("src/a.kt", "x")
        write(".git/HEAD", "x")
        write("build/b", "x")
        val listing = (files.view(".", null) as ProjectFiles.Result.Ok).output
        assertEquals("src/\nsrc/a.kt", listing)
    }

    @Test
    fun replaceNeedsExactlyOneMatch() {
        write("a.kt", "Text(a)\nText(a)\nText(b)")
        assertIs<ProjectFiles.Result.Error>(files.replace("a.kt", "Text(a)", "x"))
        assertIs<ProjectFiles.Result.Error>(files.replace("a.kt", "Text(c)", "x"))
        assertIs<ProjectFiles.Result.Error>(files.replace("missing.kt", "a", "b"))
        assertIs<ProjectFiles.Result.Ok>(files.replace("a.kt", "Text(b)", "Button()"))
        assertEquals("Text(a)\nText(a)\nButton()", File(root, "a.kt").readText())
    }

    @Test
    fun insertAddsLinesAfterTheGivenLine() {
        write("a.kt", "one\nthree")
        assertIs<ProjectFiles.Result.Ok>(files.insert("a.kt", 1, "two"))
        assertEquals("one\ntwo\nthree", File(root, "a.kt").readText())
        assertIs<ProjectFiles.Result.Error>(files.insert("a.kt", 9, "x"))
    }

    @Test
    fun changesReportOnlyRealEdits() {
        write("kept.kt", "same")
        write("edited.kt", "old")
        files.replace("kept.kt", "same", "other")
        files.replace("kept.kt", "other", "same")
        files.replace("edited.kt", "old", "new")
        files.create("dir/new.kt", "fresh")
        assertEquals(
            listOf(FileChange("edited.kt", FileChangeKind.Modified), FileChange("dir/new.kt", FileChangeKind.Added)),
            files.changes(),
        )
        assertTrue(File(root, "dir/new.kt").isFile)
    }
}
