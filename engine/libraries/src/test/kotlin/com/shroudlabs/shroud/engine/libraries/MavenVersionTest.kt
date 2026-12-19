package com.shroudlabs.shroud.engine.libraries

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MavenVersionTest {
    @Test
    fun ordersReleaseLines() {
        val ordered = listOf(
            "1.0-alpha01", "1.0-alpha02", "1.0-beta01", "1.0-rc01", "1.0", "1.0.1", "1.2", "1.10", "2.0.0-Beta1", "2.0.0",
        )
        ordered.zipWithNext().forEach { (lower, higher) ->
            assertTrue(MavenVersion.compare(lower, higher) < 0, "$lower < $higher")
            assertTrue(MavenVersion.compare(higher, lower) > 0, "$higher > $lower")
        }
    }

    @Test
    fun treatsTrailingZerosAsEqual() {
        assertEquals(0, MavenVersion.compare("1.0", "1.0.0"))
        assertEquals(0, MavenVersion.compare("1.13.0", "1.13.0"))
    }
}
