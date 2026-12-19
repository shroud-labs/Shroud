package com.shroudlabs.shroud.engine.workspace

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TemplateArchiveTest {
    private val temp = Files.createTempDirectory("archive").toFile()
    private val out = File(temp, "out").apply { mkdirs() }

    @AfterTest
    fun cleanUp() {
        temp.deleteRecursively()
    }

    @Test
    fun stripsTopFolderKeepsExecBitAndReadsCommit() {
        val commit = TemplateArchive.extract(TemplateFixture.zip(File(temp, "t.zip")), out)
        assertEquals(TemplateFixture.COMMIT, commit)
        assertTrue(File(out, "shroud.yaml").isFile)
        assertFalse(File(out, "shroud-template-hello-main").exists())
        assertTrue(File(out, "gradlew").canExecute())
        assertFalse(File(out, "README.md").canExecute())
    }

    @Test
    fun ignoresCommentThatIsNotACommit() {
        assertNull(TemplateArchive.extract(TemplateFixture.zip(File(temp, "t.zip"), comment = "hello"), out))
    }

    @Test
    fun rejectsPathTraversal() {
        listOf("x/../../evil.txt", "x/a/../../../evil.txt", "x/a\\..\\evil.txt").forEach { name ->
            val zip = TemplateFixture.zip(File(temp, "bad.zip"), entries = mapOf("x/ok.txt" to "", name to "boom"), modes = emptyMap())
            assertFailsWith<ArchiveException>(name) { TemplateArchive.extract(zip, out) }
        }
        assertFalse(File(temp, "evil.txt").exists())
    }

    @Test
    fun rejectsSymlinks() {
        val zip = TemplateFixture.zip(
            File(temp, "link.zip"),
            entries = mapOf("x/ok.txt" to "", "x/link" to "/etc/passwd"),
            modes = mapOf("x/link" to 0xA1FF),
        )
        assertFailsWith<ArchiveException> { TemplateArchive.extract(zip, out) }
    }

    @Test
    fun rejectsArchivesWithoutSingleTopFolder() {
        val zip = TemplateFixture.zip(File(temp, "flat.zip"), entries = mapOf("a/x" to "", "b/y" to ""), modes = emptyMap())
        assertFailsWith<ArchiveException> { TemplateArchive.extract(zip, out) }
    }

    @Test
    fun rejectsNonZip() {
        val notZip = File(temp, "page.zip").apply { writeText("<html>rate limited</html>") }
        assertFailsWith<java.io.IOException> { TemplateArchive.extract(notZip, out) }
    }
}
