package com.shroudlabs.shroud.engine.apk

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class AppModuleReaderTest {
    private val root: File = Files.createTempDirectory("app-module").toFile()

    private fun write(path: String, text: String) = File(root, path).apply { parentFile.mkdirs() }.writeText(text)

    private fun template() {
        write("settings.gradle.kts", "include(\":composeApp\")\ninclude(\":androidApp\")")
        write(
            "gradle/libs.versions.toml",
            "[versions]\nminSdk = \"24\"\ntargetSdk = \"36\" # comment\n\n[libraries]\nx = { module = \"a:b\", version = \"1\" }",
        )
        write(
            "androidApp/build.gradle.kts",
            """
            plugins { alias(libs.plugins.android.application) }
            android {
                namespace = "com.example.hello"
                defaultConfig {
                    applicationId = "com.example.hello.app"
                    minSdk = libs.versions.minSdk.get().toInt()
                    targetSdk = libs.versions.targetSdk.get().toInt()
                    // CI passes BUILD_NUMBER.
                    versionCode = System.getenv("BUILD_NUMBER")?.toIntOrNull() ?: 3
                    versionName = "1.2"
                }
            }
            """.trimIndent(),
        )
        write("androidApp/src/main/AndroidManifest.xml", "<manifest/>")
        write("androidApp/src/main/kotlin/MainActivity.kt", "class MainActivity")
        write("androidApp/src/main/res/values/strings.xml", "<resources/>")
        write(
            "composeApp/build.gradle.kts",
            "plugins { alias(libs.plugins.kotlin.multiplatform) }\nkotlin { android { namespace = \"com.example.shared\" } }",
        )
        write("composeApp/src/androidMain/res/values/strings.xml", "<resources/>")
    }

    @Test
    fun readsTheTemplateAppModule() {
        template()
        val app = assertIs<AppModuleResult.Found>(AppModuleReader.read(root)).app
        assertEquals(":androidApp", app.path)
        assertEquals("com.example.hello", app.resources.namespace)
        assertEquals("com.example.hello.app", app.applicationId)
        assertEquals(AppModuleReader.MIN_SDK_FLOOR, app.minSdk)
        assertEquals(36, app.targetSdk)
        assertEquals(3, app.versionCode)
        assertEquals("1.2", app.versionName)
        assertEquals(listOf(File(root, "androidApp/src/main/kotlin")), app.sourceRoots)
        assertEquals(listOf("com.example.shared"), app.libraryResources.map { it.namespace })
    }

    @Test
    fun multiplatformAppModuleIsReported() {
        write("settings.gradle.kts", "include(\":composeApp\")")
        write("composeApp/build.gradle.kts", "plugins { kotlin(\"multiplatform\"); id(\"com.android.application\") }")
        val result = assertIs<AppModuleResult.Unsupported>(AppModuleReader.read(root))
        assertTrue("multiplatform" in result.problem)
    }

    @Test
    fun noAppModuleIsReported() {
        write("settings.gradle.kts", "include(\":shared\")")
        write("shared/build.gradle.kts", "plugins { id(\"com.android.library\") }")
        assertIs<AppModuleResult.Unsupported>(AppModuleReader.read(root))
    }
}
