package com.shroudlabs.shroud.engine.git

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SecretRedactorTest {
    private val redactor = SecretRedactor.bundled()

    @Test
    fun hidesOnlyTheLinesThatLookLikeSecrets() {
        val key = "sk-" + "ant-" + "k".repeat(30)
        val text = "# Rules\nUse the key $key for tests\nKeep it short."
        assertEquals("# Rules\n${SecretRedactor.HIDDEN_LINE}\nKeep it short.", redactor.redact(text))
    }

    @Test
    fun forbidsSecretFilesButNotRuleFiles() {
        assertTrue(redactor.isForbidden("local.properties"))
        assertTrue(redactor.isForbidden("androidApp/google-services.json"))
        assertFalse(redactor.isForbidden("CLAUDE.md"))
        assertFalse(redactor.isForbidden(".claude/skills/screens/SKILL.md"))
    }
}
