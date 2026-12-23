package com.shroudlabs.shroud.engine.libraries

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PlatformManifestTest {
    private val manifest = PlatformManifest.parse(
        """
        {
          "kotlin": "2.4.21",
          "libraries": [
            "io.ktor:ktor-client-core:3.6.2",
            "io.ktor:ktor-client-core-jvm:3.6.2",
            "org.jetbrains.compose.material3:material3:1.13.0",
            "org.jetbrains.kotlin:kotlin-stdlib:2.4.21"
          ],
          "catalog": [
            { "alias": "ktor-client-core", "library": "io.ktor:ktor-client-core:3.6.2" }
          ]
        }
        """.trimIndent(),
    )

    @Test
    fun readsTheCatalogEntries() {
        assertEquals(listOf(PlatformLibrary("ktor-client-core", Coordinate("io.ktor", "ktor-client-core"), "3.6.2")), manifest.catalog)
        assertEquals(emptyList(), PlatformManifest.parse("""{"kotlin":"2.4.21","libraries":[]}""").catalog)
    }

    @Test
    fun providesOlderAndEqualVersions() {
        assertEquals("2.4.21", manifest.kotlinVersion)
        assertEquals(PlatformMatch.Provided("3.6.2"), manifest.match("io.ktor", "ktor-client-core", "3.6.2"))
        assertEquals(PlatformMatch.Provided("3.6.2"), manifest.match("io.ktor", "ktor-client-core", "3.0.0"))
        assertEquals(PlatformMatch.Provided("1.13.0"), manifest.match("org.jetbrains.compose.material3", "material3", null))
    }

    @Test
    fun oldStdlibArtifactsAreTheStdlib() {
        assertEquals(PlatformMatch.Provided("2.4.21"), manifest.match("org.jetbrains.kotlin", "kotlin-stdlib-jdk8", "1.8.22"))
        assertEquals(PlatformMatch.Provided("2.4.21"), manifest.match("org.jetbrains.kotlin", "kotlin-stdlib-common", "1.8.22"))
        assertEquals(PlatformMatch.NotInPlatform, manifest.match("org.jetbrains.kotlin", "kotlin-reflect", "1.8.22"))
    }

    @Test
    fun reportsNewerAndMissingLibraries() {
        assertEquals(
            PlatformMatch.NewerThanPlatform("1.14.0-alpha01", "1.13.0"),
            manifest.match("org.jetbrains.compose.material3", "material3", "1.14.0-alpha01"),
        )
        assertEquals(PlatformMatch.NewerThanPlatform("2.5.0", "2.4.21"), manifest.match("org.jetbrains.kotlin", "kotlin-stdlib", "2.5.0"))
        assertEquals(PlatformMatch.NotInPlatform, manifest.match("io.coil-kt.coil3", "coil-compose", "3.0.0"))
    }

    @Test
    fun rejectsMalformedCoordinates() {
        assertFailsWith<IllegalArgumentException> { PlatformManifest.parse("""{"kotlin":"2.4.21","libraries":["io.ktor:3.6.2"]}""") }
    }
}
