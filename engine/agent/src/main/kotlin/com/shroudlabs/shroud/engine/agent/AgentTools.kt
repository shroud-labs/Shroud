package com.shroudlabs.shroud.engine.agent

import com.anthropic.core.JsonValue
import com.anthropic.models.beta.messages.BetaTool
import com.anthropic.models.beta.messages.BetaToolTextEditor20250728

/** Tool declarations, in a fixed order so the cached prefix never changes between requests. */
internal object AgentTools {
    const val EDITOR = "str_replace_based_edit_tool"
    const val LIST_FILES = "list_files"
    const val SELECTED_NODE = "get_selected_node"
    const val VALIDATE = "validate"
    const val API_SPEC = "read_api_spec"
    const val FINISH = "finish"

    val editor: BetaToolTextEditor20250728 = BetaToolTextEditor20250728.builder()
        .maxCharacters(ProjectFiles.MAX_FILE_BYTES.toLong())
        .build()

    val custom: List<BetaTool> = listOf(
        tool(
            LIST_FILES,
            "List the project's files (build output and .git are hidden). Call this first when you don't " +
                "know where something lives. Pass an empty prefix for everything, or a folder path to narrow it.",
            "prefix" to stringProp("Folder path prefix, or empty for all files"),
        ),
        tool(
            SELECTED_NODE,
            "Return the element the user pointed at in the preview (its Shroud ID and source lines). Call this " +
                "whenever the request says \"this\", \"here\", \"that\" or otherwise refers to something on screen.",
        ),
        tool(
            VALIDATE,
            "Check the project the way Shroud will run it: compile errors, the entry point from shroud.yaml and, " +
                "where CLAUDE.md defines a preview subset, code outside it. Errors come as path:line:column. Call this " +
                "after editing and fix every error it reports.",
        ),
        tool(
            API_SPEC,
            "Read an OpenAPI spec listed in shroud.yaml. Pass an empty path to list the available specs. Call " +
                "this before writing or changing code that talks to a backend.",
            "path" to stringProp("Spec path from the list, or empty to list them"),
        ),
        tool(
            FINISH,
            "Call this once, when the change is done and validate reports no errors. Shroud validates again; " +
                "if that fails you get the errors back and must fix them.",
            "summary" to stringProp(
                "One or two short sentences for the app's owner, who is not a developer: what changed on screen, " +
                    "in everyday words. No file names, code or jargon.",
            ),
            "commit_message" to stringProp("Git commit subject: imperative, at most 60 characters, no trailing period"),
        ),
    )

    private fun stringProp(description: String) = mapOf("type" to "string", "description" to description)

    private fun tool(name: String, description: String, vararg props: Pair<String, Map<String, String>>): BetaTool {
        val properties = BetaTool.InputSchema.Properties.builder()
        props.forEach { (key, schema) -> properties.putAdditionalProperty(key, JsonValue.from(schema)) }
        return BetaTool.builder()
            .name(name)
            .description(description)
            .strict(true)
            .eagerInputStreaming(true)
            .inputSchema(
                BetaTool.InputSchema.builder()
                    .properties(properties.build())
                    .required(props.map { it.first })
                    .putAdditionalProperty("additionalProperties", JsonValue.from(false))
                    .build(),
            )
            .build()
    }
}

/**
 * A tool call's input as parsed by the SDK. With eager input streaming the server doesn't validate
 * it, so every accessor checks the type and [ToolInputException] becomes an error tool result.
 */
internal class ToolInput(private val values: Map<String, Any?>) {
    fun string(key: String): String = values[key] as? String ?: throw ToolInputException("$key must be a string")

    fun optionalString(key: String): String? = values[key]?.let { it as? String ?: throw ToolInputException("$key must be a string") }

    fun int(key: String): Int = (values[key] as? Number)?.toInt() ?: throw ToolInputException("$key must be a number")

    fun intList(key: String): List<Int>? = values[key]?.let { raw ->
        (raw as? List<*>)?.map { (it as? Number)?.toInt() ?: throw ToolInputException("$key must be numbers") }
            ?: throw ToolInputException("$key must be a list of numbers")
    }

    companion object {
        fun parse(raw: JsonValue): ToolInput {
            val map = try {
                raw.convert(Map::class.java)
            } catch (e: IllegalArgumentException) {
                throw ToolInputException("Tool input is not a JSON object")
            } catch (e: RuntimeException) {
                throw ToolInputException("Tool input is not valid JSON")
            }
            @Suppress("UNCHECKED_CAST")
            return ToolInput((map as? Map<String, Any?>) ?: throw ToolInputException("Tool input is not a JSON object"))
        }
    }
}

internal class ToolInputException(message: String) : Exception(message)
