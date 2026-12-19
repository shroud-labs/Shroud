package com.shroudlabs.shroud.engine.workspace

/**
 * What the user chooses when creating an app from the template. [packageName] is entered by
 * the user and becomes both the Android applicationId and the iOS bundle ID.
 */
data class NewProjectSpec(
    val appName: String,
    val packageName: String,
    val repoName: String,
) {
    fun problems(): Set<SpecProblem> = buildSet {
        val name = appName.trim()
        if (name.isEmpty()) add(SpecProblem.AppNameBlank)
        if (name.length > MAX_APP_NAME) add(SpecProblem.AppNameTooLong)
        if (name.any { it.isISOControl() }) add(SpecProblem.AppNameInvalid)
        if (!isValidPackageName(packageName)) add(SpecProblem.PackageNameInvalid)
        if (!REPO_NAME.matches(repoName)) add(SpecProblem.RepoNameInvalid)
    }

    companion object {
        const val MAX_APP_NAME = 30

        /**
         * Lowercase dot-separated segments that are valid for Android and iOS at once: no
         * underscores (iOS bundle IDs reject them) and no Java or Kotlin keywords.
         */
        fun isValidPackageName(value: String): Boolean {
            if (value.length > MAX_PACKAGE_NAME || !PACKAGE_NAME.matches(value)) return false
            return value.split('.').none { it in RESERVED }
        }

        private const val MAX_PACKAGE_NAME = 150
        private val PACKAGE_NAME = Regex("[a-z][a-z0-9]*(\\.[a-z][a-z0-9]*)+")
        private val REPO_NAME = Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,99}")
        private val RESERVED = setOf(
            "abstract", "as", "assert", "boolean", "break", "byte", "case", "catch", "char", "class",
            "const", "continue", "default", "do", "double", "else", "enum", "extends", "false", "final",
            "finally", "float", "for", "fun", "goto", "if", "implements", "import", "in", "instanceof",
            "int", "interface", "is", "long", "native", "new", "null", "object", "package", "private",
            "protected", "public", "return", "short", "static", "strictfp", "super", "switch",
            "synchronized", "this", "throw", "throws", "transient", "true", "try", "typealias",
            "typeof", "val", "var", "void", "volatile", "when", "while",
        )
    }
}

enum class SpecProblem { AppNameBlank, AppNameTooLong, AppNameInvalid, PackageNameInvalid, RepoNameInvalid }
