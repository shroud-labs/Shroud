package com.shroudlabs.shroud.engine.workspace

/** Where a template lives and the identifiers it ships with, which bootstrap replaces. */
data class TemplateSpec(
    val owner: String,
    val repo: String,
    val ref: String,
    val packageName: String,
    val displayName: String,
) {
    val archiveUrl: String get() = "https://codeload.github.com/$owner/$repo/zip/$ref"

    companion object {
        val HelloWorld = TemplateSpec(
            owner = "shroud-labs",
            repo = "shroud-template-hello",
            ref = "main",
            packageName = "com.shroudlabs.hello",
            displayName = "Hello",
        )
    }
}
