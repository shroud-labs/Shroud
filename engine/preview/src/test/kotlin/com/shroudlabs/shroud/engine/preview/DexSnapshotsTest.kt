package com.shroudlabs.shroud.engine.preview

import com.shroudlabs.shroud.engine.workspace.EntryPoint
import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class DexSnapshotsTest {
    private val root = createTempDirectory("snapshots").toFile()
    private val snapshots = DexSnapshots(File(root, "preview"))
    private val entry = EntryPoint("a.AppKt", "App")

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun dex(name: String, bytes: String) = File(root, "cache/$name").apply {
        parentFile.mkdirs()
        writeText(bytes)
    }

    @Test
    fun stagedCopiesSurviveTheCompilerReplacingItsFiles() {
        val a = dex("a.dex", "one")
        val b = dex("b.dex", "two")
        val staged = snapshots.stage(listOf(a, b), entry)
        a.delete()
        b.writeText("changed")
        assertEquals(listOf("one", "two"), staged.dexFiles.map { it.readText() })
        assertEquals(entry, staged.entry)
        assertNull(snapshots.good())
    }

    @Test
    fun promoteReplacesTheGoodBuild() {
        snapshots.stage(listOf(dex("a.dex", "v1")), entry)
        snapshots.promote()
        assertNull(snapshots.staged())
        snapshots.stage(listOf(dex("a.dex", "v2")), EntryPoint("b.RootKt", "Root"))
        assertEquals("v1", assertNotNull(snapshots.good()).dexFiles.single().readText())
        snapshots.promote()
        val good = assertNotNull(snapshots.good())
        assertEquals("v2", good.dexFiles.single().readText())
        assertEquals("Root", good.entry.methodName)
    }

    @Test
    fun promoteWithoutStagedKeepsGood() {
        snapshots.stage(listOf(dex("a.dex", "v1")), entry)
        snapshots.promote()
        snapshots.promote()
        assertEquals("v1", assertNotNull(snapshots.good()).dexFiles.single().readText())
    }
}
