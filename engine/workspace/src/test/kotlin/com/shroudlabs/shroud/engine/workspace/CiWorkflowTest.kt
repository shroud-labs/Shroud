package com.shroudlabs.shroud.engine.workspace

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CiWorkflowTest {
    @Test
    fun `adds the workflow once and never replaces an existing one`() {
        val checkout = Files.createTempDirectory("ci").toFile()
        assertTrue(CiWorkflow.addIfMissing(checkout))
        val file = checkout.resolve(CiWorkflow.PATH)
        val text = file.readText()
        assertTrue("name: CI passed" in text)
        assertTrue("name: android-apk" in text)
        assertTrue("workflow_dispatch:" in text)
        assertTrue("\${{ needs.android.result }}" in text)
        assertTrue("LOCAL_PROPERTIES: \${{ secrets.LOCAL_PROPERTIES }}" in text)
        assertTrue("> local.properties; fi" in text)

        file.writeText("custom")
        assertFalse(CiWorkflow.addIfMissing(checkout))
        assertEquals("custom", file.readText())
        checkout.deleteRecursively()
    }
}
