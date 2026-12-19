package com.shroudlabs.shroud.engine.compiler

import com.shroudlabs.shroud.core.domain.Severity
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Real kotlinc + D8 on the host JVM against the SDK's android.jar and the stdlib, without the Compose plugin. */
class ProjectCompilerTest {
    private val stdlib = File(KotlinVersion::class.java.protectionDomain!!.codeSource.location.toURI())
    private val toolchain = Toolchain(
        kotlinHome = Files.createTempDirectory("kotlin-home").toFile(),
        libraries = listOf(stdlib),
        composePlugin = null,
        androidJar = sdkAndroidJar(),
    )
    private val out = Files.createTempDirectory("compiler-out").toFile()

    @Test
    fun compilesExpectActualAcrossModulesAndDexesThem() {
        val fixture = ProjectFixture().twoModules()
        val report = ProjectCompiler(toolchain, "t1").compile(fixture.root, out)
        assertTrue(report.ok, report.diagnostics.toString())
        assertEquals(listOf(":shared", ":composeApp"), report.modules.map { it.name })
        assertTrue(report.modules.all { m -> m.dexFiles.isNotEmpty() && m.dexFiles.all { it.length() > 0 } })
        assertTrue(report.modules.none { it.fromCache })
    }

    @Test
    fun reusesUnchangedModulesAndRebuildsDependents() {
        val fixture = ProjectFixture().twoModules()
        val compiler = ProjectCompiler(toolchain, "t1")
        compiler.compile(fixture.root, out)
        assertTrue(compiler.compile(fixture.root, out).modules.all { it.fromCache })

        fixture.write("shared/src/androidMain/kotlin/demo/shared/Platform.android.kt", """
            package demo.shared

            actual fun platformName(): String = "Phone"
        """)
        val again = compiler.compile(fixture.root, out)
        assertTrue(again.ok, again.diagnostics.toString())
        assertEquals(listOf(false, false), again.modules.map { it.fromCache })
    }

    @Test
    fun typeErrorReportsRelativePathLineAndColumn() {
        val fixture = ProjectFixture().twoModules()
        fixture.write("composeApp/src/commonMain/kotlin/demo/App.kt", """
            package demo

            import demo.shared.greeting

            fun title(): Int = greeting()
        """)
        val report = ProjectCompiler(toolchain, "t1").compile(fixture.root, out)
        val error = report.diagnostics.first { it.severity == Severity.Error }
        assertEquals("composeApp/src/commonMain/kotlin/demo/App.kt", error.range?.path)
        assertEquals(5, error.range?.startLine)
        assertEquals(20, error.range?.startColumn)
        assertTrue(report.modules.isEmpty())
    }

    @Test
    fun missingActualIsAnError() {
        val fixture = ProjectFixture().twoModules()
        File(fixture.root, "shared/src/androidMain/kotlin/demo/shared/Platform.android.kt").delete()
        File(fixture.root, "shared/src/androidMain/kotlin/demo/shared/Other.kt").apply { parentFile.mkdirs() }
            .writeText("package demo.shared\n\nfun other() = 1\n")
        val report = ProjectCompiler(toolchain, "t1").compile(fixture.root, out)
        assertTrue(!report.ok)
        assertTrue(report.diagnostics.any { it.range?.path == "shared/src/commonMain/kotlin/demo/shared/Platform.kt" }, report.diagnostics.toString())
    }

    private fun sdkAndroidJar(): File {
        // Unit tests run in the module directory; local.properties sits at the repository root.
        val properties = File("../../local.properties").takeIf { it.isFile }?.readLines().orEmpty()
        val sdk = properties.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter('=') ?: System.getenv("ANDROID_HOME")
        return File(sdk, "platforms/android-37.1/android.jar").also { check(it.isFile) { "android.jar not found at $it" } }
    }
}
