package com.shroudlabs.shroud.engine.runtime

import kotlin.test.Test
import kotlin.test.assertEquals

class PreviewCoverageTest {
    @Test
    fun templateHomeIsFullyPreviewable() {
        val coverage = PreviewCoverage.measure(listOf(SourceFile("HomeContent.kt", TEMPLATE_HOME_CONTENT)))
        assertEquals(PreviewCoverage(composables = 2, previewable = 2), coverage)
        assertEquals(100, coverage.percent)
    }

    @Test
    fun composableUsingUnknownApiIsNotPreviewable() {
        val source = """
            @Composable
            fun Good() {
                Text("hi")
            }

            @Composable
            private fun Bad() {
                Text(stringResource(Res.string.title))
            }
        """.trimIndent()
        val coverage = PreviewCoverage.measure(listOf(SourceFile("Screen.kt", source)))
        assertEquals(PreviewCoverage(composables = 2, previewable = 1), coverage)
        assertEquals(50, coverage.percent)
    }

    @Test
    fun brokenDeclarationsCountAsNotPreviewable() {
        val source = """
            class HomeViewModel : ViewModel()

            @Composable
            fun Header() {
                Text("Title")
            }

            @Composable
            fun RowScope.Chip(label: String) {
                object : Foo {}
            }
        """.trimIndent()
        val coverage = PreviewCoverage.measure(listOf(SourceFile("Screen.kt", source)))
        assertEquals(2, coverage.composables)
        assertEquals(1, coverage.previewable)
    }

    @Test
    fun callsAcrossFilesResolve() {
        val a = SourceFile("A.kt", "@Composable\nfun Card() {\n    Text(\"card\")\n}\n")
        val b = SourceFile("B.kt", "@Composable\nfun Screen() {\n    Card()\n}\n")
        assertEquals(PreviewCoverage(2, 2), PreviewCoverage.measure(listOf(a, b)))
    }

    @Test
    fun noComposablesIsZeroPercent() {
        val coverage = PreviewCoverage.measure(listOf(SourceFile("Util.kt", "fun add(a: Int, b: Int) = a + b\n")))
        assertEquals(PreviewCoverage(0, 0), coverage)
        assertEquals(0, coverage.percent)
    }
}
