package com.shroudlabs.shroud.engine.git

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * The template's `scripts/secret-patterns.json`, bundled with Shroud rather than read from the
 * checkout, because the agent can edit the checkout.
 */
internal class SecretRules(
    val version: Int,
    val lineRules: List<LineRule>,
    val forbiddenPaths: List<PathRule>,
    val allowedPaths: Set<String>,
) {
    class LineRule(val id: String, val regex: Regex)

    class PathRule(val id: String, val glob: String) {
        private val pattern = Regex(glob.split('*').joinToString(".*") { Regex.escape(it) })

        fun matches(path: String): Boolean = pattern.matches(if ('/' in glob) path else path.substringAfterLast('/'))
    }

    /** The id of the rule that forbids committing [path] at all, or null. */
    fun forbiddenPathRule(path: String): String? {
        if (path in allowedPaths || path.substringAfterLast('/') in allowedPaths) return null
        return forbiddenPaths.firstOrNull { it.matches(path) }?.id
    }

    fun lineRuleIds(line: String): List<String> = lineRules.filter { it.regex.containsMatchIn(line) }.map { it.id }

    companion object {
        const val SUPPORTED_VERSION = 1
        // Absolute: R8 repackages this class, which would break a path relative to its package.
        private const val RESOURCE = "/com/shroudlabs/shroud/engine/git/secret-patterns.json"

        fun bundled(): SecretRules {
            val text = SecretRules::class.java.getResourceAsStream(RESOURCE)
                ?.use { it.readBytes().decodeToString() }
                ?: error("Bundled $RESOURCE is missing")
            return parse(text)
        }

        fun parse(json: String): SecretRules {
            val root = Json.parseToJsonElement(json).jsonObject
            val version = root.getValue("version").jsonPrimitive.int
            require(version == SUPPORTED_VERSION) { "Unsupported secret-patterns version $version" }
            return SecretRules(
                version = version,
                lineRules = root.objects("rules").map { LineRule(it.string("id"), Regex(it.string("regex"))) },
                forbiddenPaths = root.objects("forbiddenPaths").map { PathRule(it.string("id"), it.string("glob")) },
                allowedPaths = root["allowedPaths"]?.jsonArray?.map { it.jsonPrimitive.content }?.toSet().orEmpty(),
            )
        }

        private fun JsonObject.objects(key: String) = getValue(key).jsonArray.map { it.jsonObject }

        private fun JsonObject.string(key: String) = getValue(key).jsonPrimitive.content
    }
}
