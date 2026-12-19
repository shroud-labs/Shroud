package com.shroudlabs.shroud.engine.compiler

import java.io.File
import java.net.URLClassLoader
import java.nio.file.Files
import java.util.Base64
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Generated `Res` code compiled by the real kotlinc against a stub of the Compose resources API
 * (same constructors as components-resources 1.13), then loaded on the JVM to check paths,
 * qualifiers and string offsets.
 */
class ComposeResourcesTest {
    private val stdlib = File(KotlinVersion::class.java.protectionDomain!!.codeSource.location.toURI())
    private val toolchain = Toolchain(
        kotlinHome = Files.createTempDirectory("kotlin-home").toFile(),
        libraries = listOf(stdlib),
        androidJar = sdkAndroidJar(),
    )
    private val out = Files.createTempDirectory("compiler-out").toFile()

    @Test
    fun generatesResAccessorsAndConvertsStrings() {
        val fixture = app()
        val report = ProjectCompiler(toolchain, "t1").compile(fixture.root, out)
        assertTrue(report.ok, report.diagnostics.toString())

        val assets = report.resources!!
        val prefix = "composeResources/demo_app.composeapp.generated.resources/"
        assertTrue(File(assets, prefix + "drawable/compose-multiplatform.xml").isFile)
        assertTrue(File(assets, prefix + "drawable-dark/compose-multiplatform.xml").isFile)
        assertTrue(File(assets, prefix + "font/Inter-Regular.ttf").isFile)
        assertTrue(File(assets, prefix + "files/data/config.json").isFile)
        assertEquals("legacy", File(assets, "legacy.txt").readText())
        assertEquals("asset", File(assets, "fonts/asset.txt").readText())

        val probe = probe().split('\n')
        assertEquals(
            "drawable:compose_multiplatform=${prefix}drawable-dark/compose-multiplatform.xml[DARK];" +
                "${prefix}drawable/compose-multiplatform.xml[]",
            probe[0],
        )
        assertEquals("font:Inter_Regular=${prefix}font/Inter-Regular.ttf[]", probe[1])

        val (greetingPath, greetingRange) = probe[2].split('@')
        assertEquals("${prefix}values/strings.commonMain.cvr", greetingPath)
        assertEquals("string|greeting|" + b64("Hello\n\"Shroud\" it's"), line(assets, greetingPath, greetingRange))
        val (czPath, czRange) = probe[3].split('@')
        assertEquals("${prefix}values-cs-rCZ/strings.commonMain.cvr[cs, CZ]", czPath)
        assertEquals("string|greeting|" + b64("Ahoj"), line(assets, czPath.substringBefore('['), czRange))
        val (arrayPath, arrayRange) = probe[4].split('@')
        assertEquals("string-array|planets|${b64("Earth")},${b64("Mars")}", line(assets, arrayPath, arrayRange))
        val (pluralPath, pluralRange) = probe[5].split('@')
        assertEquals("plurals|apples|one:${b64("%d apple")},other:${b64("%d apples")}", line(assets, pluralPath, pluralRange))
        assertEquals("greeting,`1st`", probe[6])
        assertEquals("composeResources/demo_app.composeapp.generated.resources/files/data/config.json", probe[7])
    }

    @Test
    fun customPackageAndUnknownFolders() {
        val fixture = app()
        fixture.write(
            "composeApp/build.gradle.kts",
            """
            plugins { kotlinMultiplatform }
            kotlin { sourceSets { commonMain.dependencies { implementation(project(":resources-stub")) } } }
            compose.resources { packageOfResClass = "demo.res"; publicResClass = true }
            """,
        )
        fixture.write("composeApp/src/commonMain/kotlin/demo/Probe.kt", "package demo\n\nfun probe(): String = demo.res.Res.getUri(\"x\")\n")
        fixture.write("composeApp/src/commonMain/composeResources/drawable-sideways/a.xml", "<vector/>")

        val report = ProjectCompiler(toolchain, "t1").compile(fixture.root, out)
        assertFalse(report.ok)
        assertTrue(report.diagnostics.any { "drawable-sideways" in it.message }, report.diagnostics.toString())

        File(fixture.root, "composeApp/src/commonMain/composeResources/drawable-sideways").deleteRecursively()
        val fixed = ProjectCompiler(toolchain, "t1").compile(fixture.root, out)
        assertTrue(fixed.ok, fixed.diagnostics.toString())
        val generated = File(out, "resources/kotlin/composeApp/demo/res/Res.kt").readText()
        assertTrue("public object Res" in generated)
        assertTrue("composeResources/demo.res/" in generated)
    }

    @Test
    fun appsWithoutResourcesGetNoFolder() {
        val report = ProjectCompiler(toolchain, "t1").compile(ProjectFixture().twoModules().root, out)
        assertTrue(report.ok, report.diagnostics.toString())
        assertEquals(null, report.resources)
    }

    private fun probe(): String {
        val roots = listOf("resources-stub", "composeApp").map { File(out, "modules/$it").listFiles()!!.single().resolve("classes") }
        URLClassLoader(roots.map { it.toURI().toURL() }.toTypedArray(), javaClass.classLoader).use { loader ->
            return loader.loadClass("demo.ProbeKt").getMethod("probe").invoke(null) as String
        }
    }

    private fun line(assets: File, path: String, range: String): String {
        val (offset, size) = range.split(':').map { it.toInt() }
        return File(assets, path).readBytes().copyOfRange(offset, offset + size).decodeToString()
    }

    private fun b64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun app() = ProjectFixture().apply {
        write("settings.gradle.kts", "rootProject.name = \"Demo-App\"\ninclude(\":composeApp\", \":resources-stub\")")
        write("resources-stub/build.gradle.kts", "plugins { kotlinMultiplatform }")
        write("resources-stub/src/commonMain/kotlin/Stub.kt", STUB)
        write(
            "composeApp/build.gradle.kts",
            "plugins { kotlinMultiplatform }\nkotlin { sourceSets { commonMain.dependencies { implementation(project(\":resources-stub\")) } } }",
        )
        val res = "composeApp/src/commonMain/composeResources"
        write("$res/drawable/compose-multiplatform.xml", "<vector/>")
        write("$res/drawable-dark/compose-multiplatform.xml", "<vector/>")
        write("$res/font/Inter-Regular.ttf", "not really a font")
        write("$res/files/data/config.json", "{}")
        write(
            "$res/values/strings.xml",
            """
            <resources>
                <string name="greeting">Hello\n\"Shroud\" it\'s</string>
                <string name="1st">First</string>
                <string-array name="planets"><item>Earth</item><item>Mars</item></string-array>
                <plurals name="apples"><item quantity="one">%d apple</item><item quantity="other">%d apples</item></plurals>
            </resources>
            """,
        )
        write("$res/values-cs-rCZ/strings.xml", "<resources><string name=\"greeting\">Ahoj</string></resources>")
        write("composeApp/src/commonMain/resources/legacy.txt", "legacy")
        write("composeApp/src/androidMain/assets/fonts/asset.txt", "asset")
        write("composeApp/src/commonMain/kotlin/demo/Probe.kt", PROBE)
    }

    private companion object {
        val STUB = """
            package org.jetbrains.compose.resources

            @RequiresOptIn annotation class InternalResourceApi
            @RequiresOptIn annotation class ExperimentalResourceApi
            interface Qualifier
            data class LanguageQualifier(val language: String) : Qualifier { override fun toString() = language }
            data class RegionQualifier(val region: String) : Qualifier { override fun toString() = region }
            enum class ThemeQualifier : Qualifier { LIGHT, DARK }
            enum class DensityQualifier : Qualifier { LDPI, MDPI, HDPI, XHDPI, XXHDPI, XXXHDPI }
            class ResourceItem(val qualifiers: Set<Qualifier>, val path: String, val offset: Long, val size: Long)
            sealed class Resource(val id: String, val items: Set<ResourceItem>)
            class DrawableResource(id: String, items: Set<ResourceItem>) : Resource(id, items)
            class FontResource(id: String, items: Set<ResourceItem>) : Resource(id, items)
            class StringResource(id: String, val key: String, items: Set<ResourceItem>) : Resource(id, items)
            class StringArrayResource(id: String, val key: String, items: Set<ResourceItem>) : Resource(id, items)
            class PluralStringResource(id: String, val key: String, items: Set<ResourceItem>) : Resource(id, items)
            suspend fun readResourceBytes(path: String): ByteArray = ByteArray(0)
            fun getResourceUri(path: String): String = path
        """

        val PROBE = """
            package demo

            import demo_app.composeapp.generated.resources.Res
            import demo_app.composeapp.generated.resources.Inter_Regular
            import demo_app.composeapp.generated.resources.allStringResources
            import demo_app.composeapp.generated.resources.apples
            import demo_app.composeapp.generated.resources.compose_multiplatform
            import demo_app.composeapp.generated.resources.greeting
            import demo_app.composeapp.generated.resources.planets
            import org.jetbrains.compose.resources.Resource
            import org.jetbrains.compose.resources.ResourceItem

            private fun Resource.files() = id + "=" + items.sortedBy { it.path }.joinToString(";") { it.path + it.qualifiers }
            private fun ResourceItem.range() = path + "@" + offset + ":" + size
            private fun Resource.plain() = items.single { it.qualifiers.isEmpty() }.range()

            fun probe(): String = listOf(
                Res.drawable.compose_multiplatform.files(),
                Res.font.Inter_Regular.files(),
                Res.string.greeting.plain(),
                Res.string.greeting.items.single { it.qualifiers.isNotEmpty() }.let { it.path + it.qualifiers + "@" + it.offset + ":" + it.size },
                Res.array.planets.plain(),
                Res.plurals.apples.plain(),
                Res.allStringResources.keys.joinToString(",") { if (it == "1st") "`1st`" else it },
                Res.getUri("files/data/config.json"),
            ).joinToString("\n")
        """
    }
}
