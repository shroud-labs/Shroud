package com.shroudlabs.shroud.engine.apk

import java.io.File
import java.lang.reflect.Modifier
import java.net.URLClassLoader
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RClassesTest {
    private val finalTable = SymbolTable.parse(
        """
        int id wrapped_composition_tag 0x7f080001
        int id other 0x7f080002
        int string app_name 0x7f0c0001
        int[] styleable Font { 0x7f040001, 0x7f040002 }
        int styleable Font_font 1
        """.trimIndent(),
    )

    @Test
    fun appRHasEveryTypeAndValue() {
        val out = Files.createTempDirectory("r").toFile()
        RClasses.writeR(finalTable, "com.example", out)
        val loader = URLClassLoader(arrayOf(out.toURI().toURL()))
        val id = loader.loadClass("com.example.R\$id")
        assertEquals(0x7f080001, id.getField("wrapped_composition_tag").getInt(null))
        assertEquals(0x7f0c0001, loader.loadClass("com.example.R\$string").getField("app_name").getInt(null))
        val font = loader.loadClass("com.example.R\$styleable").getField("Font")
        assertContentEquals(intArrayOf(0x7f040001, 0x7f040002), font.get(null) as IntArray)
        assertEquals(Modifier.PUBLIC or Modifier.STATIC or Modifier.FINAL, font.modifiers)
        assertEquals(listOf("id", "string", "styleable").sorted(), loader.loadClass("com.example.R").declaredClasses.map { it.simpleName }.sorted())
    }

    @Test
    fun libraryRKeepsOnlyItsOwnNamesWithFinalValues() {
        val library = SymbolTable.parse("int id wrapped_composition_tag 0x0\nint styleable Font_font 0")
        val out = Files.createTempDirectory("r").toFile()
        RClasses.writeR(finalTable.restrictTo(library), "androidx.compose.ui", out)
        val loader = URLClassLoader(arrayOf(out.toURI().toURL()))
        val id = loader.loadClass("androidx.compose.ui.R\$id")
        assertEquals(0x7f080001, id.getField("wrapped_composition_tag").getInt(null))
        assertNull(id.fields.firstOrNull { it.name == "other" })
        assertEquals(1, loader.loadClass("androidx.compose.ui.R\$styleable").getField("Font_font").getInt(null))
        assertEquals(false, File(out, "androidx/compose/ui/R\$string.class").exists())
    }

    @Test
    fun buildConfigCarriesTheAppValues() {
        val out = Files.createTempDirectory("bc").toFile()
        RClasses.writeBuildConfig("com.example", "com.example.app", 5, "2.0", out)
        val config = URLClassLoader(arrayOf(out.toURI().toURL())).loadClass("com.example.BuildConfig")
        assertEquals("com.example.app", config.getField("APPLICATION_ID").get(null))
        assertEquals(5, config.getField("VERSION_CODE").getInt(null))
        assertEquals(false, config.getField("DEBUG").getBoolean(null))
    }
}
