package com.shroudlabs.shroud.engine.git

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecretRulesTest {
    private val rules = SecretRules.bundled()
    private val scanner = SecretScanner(rules)

    // Built at runtime so this file never contains a match itself.
    private val samples = mapOf(
        "private-key" to "-----BEGIN " + "RSA PRIVATE KEY-----",
        "aws-access-key-id" to "AKIA" + "Z".repeat(16),
        "github-token" to "ghp_" + "x".repeat(36),
        "github-fine-grained-pat" to "github_pat_" + "y".repeat(30),
        "anthropic-api-key" to "sk-" + "ant-" + "k".repeat(30),
        "openai-api-key" to "sk-" + "proj-" + "o".repeat(40),
        "google-api-key" to "AIza" + "g".repeat(35),
        "google-oauth-client-secret" to "GOCSPX-" + "c".repeat(28),
        "gcp-service-account" to "\"type\": \"service_" + "account\"",
        "slack-token" to "xox" + "b-" + "1234567890ab",
        "slack-webhook" to "https://hooks.slack.com/services/" + "T000/B000/abc123",
        "stripe-secret-key" to "sk_" + "live_" + "s".repeat(24),
        "npm-token" to "npm_" + "n".repeat(36),
        "url-credentials" to "https://user:" + "hunter22" + "@example.com",
        "generic-secret-assignment" to "val apiKey = \"" + "abc123".repeat(4) + "\"",
    )

    @Test
    fun bundledRulesParseAndEveryRuleHasASample() {
        assertEquals(SecretRules.SUPPORTED_VERSION, rules.version)
        assertEquals(rules.lineRules.map { it.id }.toSet(), samples.keys)
    }

    @Test
    fun everyRuleMatchesItsSample() {
        samples.forEach { (id, sample) -> assertTrue(id in rules.lineRuleIds(sample), "$id should match its sample") }
    }

    @Test
    fun placeholdersAndOrdinaryCodePass() {
        listOf(
            "val apiKey = BuildConfig.API_KEY",
            "val token = \"YOUR_TOKEN_HERE_PLEASE_REPLACE\"",
            "Text(\"Hello World\")",
            "val password = System.getenv(\"PASSWORD\")",
        ).forEach { assertTrue(rules.lineRuleIds(it).isEmpty(), "'$it' should pass") }
    }

    @Test
    fun forbiddenPathsMatchNamesAndAllowList() {
        assertEquals("local-properties", rules.forbiddenPathRule("local.properties"))
        assertEquals("firebase-config", rules.forbiddenPathRule("androidApp/google-services.json"))
        assertEquals("env-file", rules.forbiddenPathRule("config/.env.production"))
        assertEquals("service-account", rules.forbiddenPathRule("keys/my-service-account-prod.json"))
        assertNull(rules.forbiddenPathRule(".env.example"))
        assertNull(rules.forbiddenPathRule("composeApp/src/commonMain/kotlin/App.kt"))
    }

    @Test
    fun onlyAddedLinesAreReported() {
        val secret = "AKIA" + "A".repeat(16)
        val old = "line one\nval k = \"$secret\"\n".toByteArray()
        val new = "line one\nval k = \"$secret\"\nline three\nval j = \"$secret\"\n".toByteArray()
        val findings = scanner.scanText("App.kt", old, new)
        assertEquals(listOf(4), findings.map { it.line })
    }

    @Test
    fun binaryContentIsSkippedButPathStillChecked() {
        val bytes = byteArrayOf(0, 1, 2) + ("AKIA" + "B".repeat(16)).toByteArray()
        assertTrue(scanner.scanText("image.png", null, bytes).isEmpty())
        assertEquals(listOf("keystore"), scanner.scanText("release.keystore", null, bytes).map { it.ruleId })
    }
}
