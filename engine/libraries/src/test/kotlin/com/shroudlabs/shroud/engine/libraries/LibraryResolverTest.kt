package com.shroudlabs.shroud.engine.libraries

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class LibraryResolverTest {
    private val cache = Files.createTempDirectory("maven").toFile()
    private val maven = FakeMaven()
    private val platform = PlatformManifest(
        kotlinVersion = "2.4.21",
        libraries = mapOf(
            Coordinate("org.jetbrains.kotlin", "kotlin-stdlib") to "2.4.21",
            Coordinate("androidx.core", "core") to "1.19.0",
        ),
    )

    @AfterTest
    fun cleanUp() {
        cache.deleteRecursively()
    }

    private suspend fun resolve(vararg roots: String): Resolution =
        LibraryResolver(MavenRepository(cache, maven.client()), platform, offline = false).resolve(
            roots.map { it.split(':').let { (g, m, v) -> DeclaredLibrary(g, m, v) } },
        )

    private fun Resolution.names() = libraries.map { "${it.coordinate}:${it.version}" }

    @Test
    fun followsKmpRedirectAndSkipsThePlatform() = runTest {
        maven.kmpLibrary("io.coil-kt.coil3", "coil-core", "3.6.3", "org.jetbrains.kotlin:kotlin-stdlib:2.4.10", "com.example:util:1.0")
        maven.pomLibrary("com.example", "util", "1.0")

        val resolution = resolve("io.coil-kt.coil3:coil-core:3.6.3")

        assertEquals(emptyList(), resolution.problems)
        assertEquals(
            listOf("io.coil-kt.coil3:coil-core:3.6.3", "io.coil-kt.coil3:coil-core-android:3.6.3", "com.example:util:1.0"),
            resolution.names(),
        )
        assertEquals(listOf("coil-core-android-3.6.3.aar"), resolution.libraries[1].files.map { it.name })
        assertTrue(maven.requests.none { "kotlin-stdlib" in it })
    }

    @Test
    fun newerMinorOfAPlatformLibraryIsAProblemButNewerPatchIsNot() = runTest {
        maven.kmpLibrary("com.example", "new", "1.0", "org.jetbrains.kotlin:kotlin-stdlib:2.5.0", "androidx.core:core:1.19.1")

        val resolution = resolve("com.example:new:1.0")

        assertEquals(
            listOf<LibraryProblem>(LibraryProblem.NeedsNewerPlatform("org.jetbrains.kotlin:kotlin-stdlib", "2.5.0", "2.4.21")),
            resolution.problems,
        )
    }

    @Test
    fun directRequestForANewerPlatformPatchIsAProblem() = runTest {
        val resolution = resolve("androidx.core:core:1.19.1")
        assertEquals(listOf<LibraryProblem>(LibraryProblem.NeedsNewerPlatform("androidx.core:core", "1.19.1", "1.19.0")), resolution.problems)
    }

    @Test
    fun highestRequestedVersionWins() = runTest {
        maven.pomLibrary("com.example", "a", "1.0", "com.example:c:1.0")
        maven.pomLibrary("com.example", "b", "1.0", "com.example:c:2.0")
        maven.pomLibrary("com.example", "c", "1.0", "com.example:only-in-old:1.0")
        maven.pomLibrary("com.example", "c", "2.0")

        val resolution = resolve("com.example:a:1.0", "com.example:b:1.0")

        assertEquals(emptyList(), resolution.problems)
        assertEquals(listOf("com.example:a:1.0", "com.example:b:1.0", "com.example:c:2.0"), resolution.names())
    }

    @Test
    fun appliesParentPropertiesAndImportedBoms() = runTest {
        maven.put(
            "com.example", "parent", "5", "pom",
            """<project><groupId>com.example</groupId><artifactId>parent</artifactId><version>5</version><packaging>pom</packaging>
               <properties><util.version>1.0</util.version></properties>
               <dependencyManagement><dependencies>
                 <dependency><groupId>com.example</groupId><artifactId>bom</artifactId><version>2</version><type>pom</type><scope>import</scope></dependency>
               </dependencies></dependencyManagement></project>""".toByteArray(),
        )
        maven.put(
            "com.example", "bom", "2", "pom",
            """<project><groupId>com.example</groupId><artifactId>bom</artifactId><version>2</version><packaging>pom</packaging>
               <dependencyManagement><dependencies>
                 <dependency><groupId>com.example</groupId><artifactId>managed</artifactId><version>3.0</version></dependency>
               </dependencies></dependencyManagement></project>""".toByteArray(),
        )
        maven.put(
            "com.example", "lib", "1.0", "pom",
            """<project><parent><groupId>com.example</groupId><artifactId>parent</artifactId><version>5</version></parent>
               <artifactId>lib</artifactId><version>1.0</version><dependencies>
                 <dependency><groupId>${'$'}{project.groupId}</groupId><artifactId>util</artifactId><version>${'$'}{util.version}</version></dependency>
                 <dependency><groupId>com.example</groupId><artifactId>managed</artifactId></dependency>
                 <dependency><groupId>com.example</groupId><artifactId>test-only</artifactId><version>1</version><scope>test</scope></dependency>
                 <dependency><groupId>com.example</groupId><artifactId>optional</artifactId><version>1</version><optional>true</optional></dependency>
               </dependencies></project>""".toByteArray(),
        )
        maven.put("com.example", "lib", "1.0", "jar", FakeMaven.jar("Lib"))
        maven.pomLibrary("com.example", "util", "1.0")
        maven.pomLibrary("com.example", "managed", "3.0")

        val resolution = resolve("com.example:lib:1.0")

        assertEquals(emptyList(), resolution.problems)
        assertEquals(listOf("com.example:lib:1.0", "com.example:util:1.0", "com.example:managed:3.0"), resolution.names())
    }

    @Test
    fun reportsMissingAndUnversionedLibraries() = runTest {
        maven.pomLibrary("com.example", "lib", "1.0", "com.example:unversioned")

        val resolution = resolve("com.example:lib:1.0", "com.example:missing:1.0")

        assertEquals(
            setOf(LibraryProblem.NotFound("com.example:missing:1.0"), LibraryProblem.NoVersion("com.example:unversioned")),
            resolution.problems.toSet(),
        )
    }

    @Test
    fun reportsLibrariesWithoutAnAndroidVariant() = runTest {
        maven.put("com.example", "ios", "1.0", "pom", "<project><!-- published-with-gradle-metadata --></project>".toByteArray())
        maven.put(
            "com.example", "ios", "1.0", "module",
            """{"variants":[{"name":"iosArm64ApiElements","attributes":{"org.gradle.usage":"kotlin-api","org.jetbrains.kotlin.platform.type":"native"}}]}"""
                .toByteArray(),
        )
        val problem = resolve("com.example:ios:1.0").problems.single()
        assertIs<LibraryProblem.NoAndroidVariant>(problem)
    }

    @Test
    fun readsNothingAgainOnceCached() = runTest {
        maven.pomLibrary("com.example", "lib", "1.0")
        resolve("com.example:lib:1.0")
        val count = maven.requests.size
        maven.online = false

        val again = LibraryResolver(MavenRepository(cache, maven.client()), platform, offline = true)
            .resolve(listOf(DeclaredLibrary("com.example", "lib", "1.0")))

        assertEquals(listOf("com.example:lib:1.0"), again.names())
        assertEquals(count, maven.requests.size)
        assertTrue(File(cache, "com/example/lib/1.0/lib-1.0.pom").isFile)
    }
}
