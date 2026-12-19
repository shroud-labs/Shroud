package com.shroudlabs.shroud.engine.compiler

import java.io.File
import java.nio.file.Files

internal class ProjectFixture {
    val root: File = Files.createTempDirectory("compiler-fixture").toFile()

    fun write(path: String, text: String) = File(root, path).apply { parentFile.mkdirs() }.writeText(text.trimIndent())

    /** `:shared` (expect/actual) used by `:composeApp`, plus an Android app module that must be skipped. */
    fun twoModules(): ProjectFixture = apply {
        write("settings.gradle.kts", """
            rootProject.name = "demo"
            include(":composeApp")
            include(":shared", ":androidApp") // trailing comment
            // include(":ignored")
        """)
        write("shared/build.gradle.kts", "plugins { alias(libs.plugins.kotlin.multiplatform) }")
        write("shared/src/commonMain/kotlin/demo/shared/Platform.kt", """
            package demo.shared

            expect fun platformName(): String

            fun greeting(): String = "Hello, " + platformName()
        """)
        write("shared/src/androidMain/kotlin/demo/shared/Platform.android.kt", """
            package demo.shared

            actual fun platformName(): String = "Android"
        """)
        write("shared/src/iosMain/kotlin/demo/shared/Platform.ios.kt", "this is not compiled for Android")
        write("composeApp/build.gradle.kts", """
            plugins { alias(libs.plugins.kotlin.multiplatform) }
            kotlin { sourceSets { commonMain.dependencies { implementation(projects.shared) } } }
        """)
        write("composeApp/src/commonMain/kotlin/demo/App.kt", """
            package demo

            import demo.shared.greeting

            fun title(): String = greeting().uppercase()
        """)
        write("androidApp/build.gradle.kts", """
            plugins { alias(libs.plugins.android.application) }
            dependencies { implementation(projects.composeApp) }
        """)
        write("androidApp/src/main/kotlin/demo/MainActivity.kt", "class MainActivity : ComponentActivity()")
    }
}

/** The SDK's android.jar; unit tests run in the module directory and local.properties sits at the repository root. */
internal fun sdkAndroidJar(): File {
    val properties = File("../../local.properties").takeIf { it.isFile }?.readLines().orEmpty()
    val sdk = properties.firstOrNull { it.startsWith("sdk.dir=") }?.substringAfter('=') ?: System.getenv("ANDROID_HOME")
    return File(sdk, "platforms/android-37.1/android.jar").also { check(it.isFile) { "android.jar not found at $it" } }
}
