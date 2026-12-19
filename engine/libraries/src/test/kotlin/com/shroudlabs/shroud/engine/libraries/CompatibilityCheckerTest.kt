package com.shroudlabs.shroud.engine.libraries

import com.shroudlabs.shroud.engine.workspace.ProjectShape
import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CompatibilityCheckerTest {
    private val root = Files.createTempDirectory("app").toFile()

    private val manifest = PlatformManifest.parse(
        File("../../gradle/platform.versions.toml").readText().let(VersionCatalog::parse).libraries.values
            .joinToString(prefix = """{"kotlin":"2.4.21","libraries":[""", postfix = "]}") { "\"${it.group}:${it.module}:${it.version}\"" },
    )

    private val cmpApp = ProjectShape(
        isKotlinMultiplatform = true,
        usesComposeMultiplatform = true,
        targetsAndroid = true,
        targetsIos = true,
        hasShroudConfig = true,
        sharedKotlinFiles = emptyList(),
    )

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun write(vararg files: Pair<String, String>) = files.forEach { (path, text) ->
        File(root, path).apply { parentFile.mkdirs() }.writeText(text)
    }

    private fun read(): AppBuild =
        AppBuildReader.read(root, root.walkTopDown().filter { it.isFile }.map { it.relativeTo(root).invariantSeparatorsPath }.toList())

    @Test
    fun theHelloTemplateCanRun() {
        val template = File("../../app/src/androidTest/assets/preview-template")
        val paths = template.walkTopDown().filter { it.isFile }.map { it.relativeTo(template).invariantSeparatorsPath }.toList()
        val build = AppBuildReader.read(template, paths)

        assertEquals("2.4.21", build.kotlinVersion)
        assertTrue(build.libraries.any { it.module == "activity-compose" })
        assertTrue(build.libraries.any { it.module == "koin-compose-viewmodel" && it.version == "4.2.2" })
        val report = CompatibilityChecker.assess(cmpApp, build, entryFound = true, manifest)
        assertEquals(emptyList(), report.blockers)
        assertEquals(build.libraries.size, report.providedLibraries)
        assertTrue(report.canRun)
    }

    @Test
    fun legacyTemplateVersionsComeFromGradleProperties() {
        val template = File("../../app/src/androidTest/assets/legacy-cmp-template")
        val paths = template.walkTopDown().filter { it.isFile }.map { it.relativeTo(template).invariantSeparatorsPath }.toList()
        val build = AppBuildReader.read(template, paths)

        assertEquals("1.9.21", build.kotlinVersion)
        val versions = build.libraries.associate { "${it.group}:${it.module}" to it.version }
        assertEquals("1.5.11", versions["org.jetbrains.compose.material:material"])
        assertEquals("1.5.11", versions["org.jetbrains.compose.components:components-resources"])
        assertEquals("1.6.1", versions["androidx.appcompat:appcompat"])
        val report = CompatibilityChecker.assess(cmpApp, build, entryFound = true, manifest)
        assertEquals(emptyList(), report.blockers)
    }

    @Test
    fun inlinePluginVersionsAreRead() {
        write(
            "settings.gradle.kts" to """plugins { kotlin("multiplatform").version("2.0.0"); id("org.jetbrains.compose") version "1.7.0" }""",
            "app/build.gradle.kts" to "kotlin { sourceSets { commonMain.dependencies { implementation(compose.material) } } }",
        )
        val build = read()
        assertEquals("2.0.0", build.kotlinVersion)
        assertEquals(listOf(DeclaredLibrary("org.jetbrains.compose.material", "material", "1.7.0")), build.libraries)
    }

    @Test
    fun readsEveryCatalogFormatAndSkipsTestsPlatformsAndBoms() {
        write(
            "gradle/libs.versions.toml" to """
                [versions]
                ktor = "3.6.2" # pinned
                [libraries]
                ktor-client-core = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
                ktor_logging = { group = "io.ktor", name = "ktor-client-logging", version = "3.0.0" }
                datetime = "org.jetbrains.kotlinx:kotlinx-datetime:0.8.0"
                ktor-darwin = { module = "io.ktor:ktor-client-darwin", version.ref = "ktor" }
                junit = "junit:junit:4.13.2"
                compose-bom = "androidx.compose:compose-bom:2026.01.00"
                [bundles]
                net = [
                  "ktor-client-core",
                  "ktor_logging",
                ]
                [plugins]
                kotlin-multiplatform = { id = "org.jetbrains.kotlin.multiplatform", version = "2.3.0" }
                compose = "org.jetbrains.compose:1.12.0"
            """.trimIndent(),
            "shared/build.gradle.kts" to """
                kotlin {
                    sourceSets {
                        commonMain.dependencies {
                            implementation(libs.bundles.net)
                            implementation(libs.datetime) // comment
                            implementation(compose.material3)
                            /* implementation("com.example:commented:1.0") */
                            implementation(project(":core"))
                            implementation(projects.core)
                        }
                        iosMain.dependencies {
                            implementation(libs.ktor.darwin)
                        }
                        commonTest.dependencies {
                            implementation(libs.junit)
                        }
                    }
                }
                dependencies {
                    implementation(platform(libs.compose.bom))
                    debugImplementation("com.example:debug-only:1.0")
                    testImplementation(libs.junit)
                    androidMainImplementation("com.example:android-only:2.0")
                }
            """.trimIndent(),
        )
        val build = read()

        assertEquals(
            listOf(
                "io.ktor:ktor-client-core:3.6.2",
                "io.ktor:ktor-client-logging:3.0.0",
                "org.jetbrains.kotlinx:kotlinx-datetime:0.8.0",
                "org.jetbrains.compose.material3:material3:1.12.0",
                "com.example:android-only:2.0",
            ),
            build.libraries.map { "${it.group}:${it.module}:${it.version}" },
        )
        assertEquals("2.3.0", build.kotlinVersion)
        assertFalse(build.usesKsp || build.usesKapt || build.hasNativeCode || build.startsKoinOutsideComposables)
    }

    @Test
    fun reportsEveryBlocker() {
        write(
            "build.gradle.kts" to """
                plugins {
                    kotlin("multiplatform") version "2.9.0"
                    id("com.google.devtools.ksp")
                }
                android { externalNativeBuild { cmake { path = file("CMakeLists.txt") } } }
                dependencies {
                    implementation("io.ktor:ktor-client-core:9.0.0")
                    implementation("com.squareup.okio:okio:3.9.0")
                    implementation("io.insert-koin:koin-core")
                }
            """.trimIndent(),
            "composeApp/src/androidMain/kotlin/MainApplication.kt" to "class A { fun f() { startKoin { modules() } } }",
        )
        val resolution = LibrarySetup.Blocked(
            listOf(
                LibraryProblem.NotFound("com.squareup.okio:okio:3.9.0"),
                LibraryProblem.NeedsNewerPlatform("androidx.core:core", "1.99.0", "1.19.0"),
                LibraryProblem.NativeCode("com.example:native:1.0"),
            ),
        )
        val report = CompatibilityChecker.assess(cmpApp, read(), entryFound = false, manifest, resolution)

        assertEquals(
            listOf(
                Blocker.NoEntry,
                Blocker.KoinStartedOutsideApp,
                Blocker.NewerKotlin("2.9.0", "2.4.21"),
                Blocker.NewerLibraries(listOf("ktor-client-core", "core")),
                Blocker.AnnotationProcessing,
                Blocker.NativeCode,
                Blocker.LibrariesNotFound(listOf("okio")),
            ),
            report.blockers,
        )
        assertEquals(1, report.providedLibraries)
        assertFalse(report.canRun)
    }

    @Test
    fun downloadedLibrariesDoNotBlock() {
        write("build.gradle.kts" to "dependencies { implementation(\"io.coil-kt.coil3:coil-compose:3.6.3\") }")
        val ready = CompatibilityChecker.assess(cmpApp, read(), entryFound = true, manifest, LibrarySetup.Ready(emptyList()))
        assertTrue(ready.canRun)
        val failed = CompatibilityChecker.assess(cmpApp, read(), entryFound = true, manifest, LibrarySetup.DownloadFailed("offline"))
        assertEquals(listOf<Blocker>(Blocker.LibrariesDownloadFailed), failed.blockers)
    }

    @Test
    fun startKoinInIosCodeDoesNotBlock() {
        write("composeApp/src/iosMain/kotlin/Main.kt" to "fun main() { startKoin { } }")
        assertFalse(read().startsKoinOutsideComposables)
    }

    @Test
    fun unsupportedShapeCannotRun() {
        val report = CompatibilityChecker.assess(cmpApp.copy(targetsAndroid = false), read(), entryFound = true, manifest)
        assertFalse(report.isSupported)
        assertFalse(report.canRun)
    }
}
