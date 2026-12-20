package com.shroudlabs.shroud.engine.git

/**
 * The secret rules applied to reading instead of committing: which files must never be read into
 * a prompt, and which lines to hide from text that is.
 */
class SecretRedactor internal constructor(private val rules: SecretRules) {
    fun isForbidden(path: String): Boolean = rules.forbiddenPathRule(path) != null

    fun redact(text: String): String = text.lines().joinToString("\n") { line ->
        if (rules.lineRuleIds(line).isEmpty()) line else HIDDEN_LINE
    }

    companion object {
        const val HIDDEN_LINE = "(line hidden: it looks like a secret)"

        fun bundled(): SecretRedactor = SecretRedactor(SecretRules.bundled())
    }
}
