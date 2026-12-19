package com.shroudlabs.shroud.engine.libraries

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class LibraryStoreTest {
    private val root = Files.createTempDirectory("libraries").toFile()
    private val manifestFile = File(root, "project/build/libraries.json")
    private val maven = FakeMaven()
    private val store = LibraryStore(File(root, "cache"), maven.client())
    private val platform = PlatformManifest("2.4.21", mapOf(Coordinate("androidx.core", "core") to "1.19.0"))

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private suspend fun prepare(vararg roots: String, offline: Boolean = false) = store.prepare(
        roots.map { it.split(':').let { (g, m, v) -> DeclaredLibrary(g, m, v) } },
        platform,
        manifestFile,
        offline,
    )

    @Test
    fun platformOnlyAppsNeedNothing() = runTest {
        assertEquals(LibrarySetup.Ready(emptyList()), prepare("androidx.core:core:1.19.0"))
        assertEquals(emptyList(), maven.requests)
    }

    @Test
    fun downloadsExtractsAndThenWorksOffline() = runTest {
        maven.kmpLibrary("io.coil-kt.coil3", "coil-core", "3.6.3", "com.example:util:1.0")
        maven.pomLibrary("com.example", "util", "1.0")

        val first = assertIs<LibrarySetup.Ready>(prepare("io.coil-kt.coil3:coil-core:3.6.3", "androidx.core:core:1.19.0"))

        assertEquals(listOf("classes.jar", "libs-0.jar", "util-1.0.jar"), first.jars.map { it.name })
        assertTrue(first.jars.all { it.isFile })
        assertTrue(manifestFile.isFile)

        maven.online = false
        val requests = maven.requests.size
        assertEquals(first, prepare("io.coil-kt.coil3:coil-core:3.6.3", "androidx.core:core:1.19.0"))
        manifestFile.delete()
        assertEquals(first, prepare("io.coil-kt.coil3:coil-core:3.6.3", "androidx.core:core:1.19.0", offline = true))
        assertEquals(requests, maven.requests.size)
    }

    @Test
    fun changedLibrariesInvalidateTheProjectList() = runTest {
        maven.pomLibrary("com.example", "a", "1.0")
        maven.pomLibrary("com.example", "a", "2.0")
        prepare("com.example:a:1.0")
        val second = assertIs<LibrarySetup.Ready>(prepare("com.example:a:2.0"))
        assertEquals(listOf("a-2.0.jar"), second.jars.map { it.name })
    }

    @Test
    fun nativeCodeIsReported() = runTest {
        maven.put(
            "com.example", "native", "1.0", "pom",
            "<project><artifactId>native</artifactId><version>1.0</version><packaging>aar</packaging></project>".toByteArray(),
        )
        maven.put("com.example", "native", "1.0", "aar", FakeMaven.aar("Native", native = true))

        assertEquals(
            LibrarySetup.Blocked(listOf(LibraryProblem.NativeCode("com.example:native:1.0"))),
            prepare("com.example:native:1.0"),
        )
    }

    @Test
    fun manifestProvidersAreListedAndKeptInTheProjectList() = runTest {
        maven.put(
            "com.example", "res", "1.0", "pom",
            "<project><artifactId>res</artifactId><version>1.0</version><packaging>aar</packaging></project>".toByteArray(),
        )
        val manifest = """
            <manifest xmlns:android="http://schemas.android.com/apk/res/android" package="com.example.res">
              <application>
                <provider android:authorities="${'$'}{applicationId}.a" android:name=".ContextProvider" android:exported="false"/>
                <provider
                    android:name="com.other.Init"
                    android:authorities="x"/>
              </application>
            </manifest>
        """.trimIndent()
        maven.put("com.example", "res", "1.0", "aar", FakeMaven.aar("Res", manifest = manifest))

        val first = assertIs<LibrarySetup.Ready>(prepare("com.example:res:1.0"))
        assertEquals(listOf("com.example.res.ContextProvider", "com.other.Init"), first.providers)
        maven.online = false
        assertEquals(first, prepare("com.example:res:1.0"))
    }

    @Test
    fun offlineWithoutCacheIsADownloadFailure() = runTest {
        assertIs<LibrarySetup.DownloadFailed>(prepare("com.example:a:1.0", offline = true))
        maven.online = false
        assertIs<LibrarySetup.DownloadFailed>(prepare("com.example:a:1.0"))
    }
}
