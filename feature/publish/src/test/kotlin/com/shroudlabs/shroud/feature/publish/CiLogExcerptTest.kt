package com.shroudlabs.shroud.feature.publish

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CiLogExcerptTest {
    private val ESC = "\u001B"

    @Test
    fun errorLinesComeFirstWithoutTimestampsColoursOrRunnerPaths() {
        val log = """
            2026-12-20T10:00:00.1234567Z ##[group]Run ./gradlew assembleDebug
            2026-12-20T10:00:01.0000000Z > Task :composeApp:compileDebugKotlinAndroid
            2026-12-20T10:00:02.0000000Z ${ESC}[31me: file:///home/runner/work/app/app/composeApp/src/commonMain/kotlin/App.kt:3:1 Unresolved reference 'Foo'.${ESC}[0m
            2026-12-20T10:00:03.0000000Z /Users/runner/work/app/app/iosApp/iosApp/ContentView.swift:5:9: error: cannot find 'Bar' in scope
            2026-12-20T10:00:04.0000000Z ##[endgroup]
            2026-12-20T10:00:05.0000000Z BUILD FAILED in 1m
        """.trimIndent()

        val excerpt = CiLogExcerpt.of("Android", listOf("Build"), log, maxChars = 2_000)

        assertEquals(
            """
            Job "Android" failed at step "Build".
            Error lines:
            e: composeApp/src/commonMain/kotlin/App.kt:3:1 Unresolved reference 'Foo'.
            iosApp/iosApp/ContentView.swift:5:9: error: cannot find 'Bar' in scope
            End of the log:
            Run ./gradlew assembleDebug
            > Task :composeApp:compileDebugKotlinAndroid
            e: composeApp/src/commonMain/kotlin/App.kt:3:1 Unresolved reference 'Foo'.
            iosApp/iosApp/ContentView.swift:5:9: error: cannot find 'Bar' in scope
            BUILD FAILED in 1m
            """.trimIndent(),
            excerpt,
        )
    }

    @Test
    fun aLongLogKeepsItsEndWithinTheBudget() {
        val log = (1..5_000).joinToString("\n") { "line $it" }

        val excerpt = CiLogExcerpt.of("iOS", emptyList(), log, maxChars = 500)

        assertTrue(excerpt.length <= 500)
        assertTrue(excerpt.endsWith("line 5000"))
        assertTrue(excerpt.startsWith("Job \"iOS\" failed.\nEnd of the log:\n"))
    }
}
