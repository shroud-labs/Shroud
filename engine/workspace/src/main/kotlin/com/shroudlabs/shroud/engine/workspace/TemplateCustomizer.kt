package com.shroudlabs.shroud.engine.workspace

import java.io.File

internal class TemplateDriftException(message: String) : Exception(message)

/**
 * Turns an extracted template into the user's app: moves and rewrites the package, sets the
 * display name on Android and iOS, and names the Gradle root project after the repo.
 * Internal names (`HelloTheme`, `Hello.app`, `PRODUCT_NAME`) stay, so the Xcode project and
 * CI keep working. Every anchor that is missing throws [TemplateDriftException]: the template
 * changed and this code must follow.
 */
internal class TemplateCustomizer(private val template: TemplateSpec) {
    fun apply(root: File, spec: NewProjectSpec) {
        val appName = spec.appName.trim()
        if (spec.packageName != template.packageName) movePackageDirs(root, spec.packageName)
        rewritePackageReferences(root, spec.packageName)
        replaceOnce(root, ANDROID_STRINGS, APP_NAME_RESOURCE) { "${it.groupValues[1]}${androidString(appName)}${it.groupValues[2]}" }
        replaceOnce(root, IOS_INFO_PLIST, DISPLAY_NAME_PLIST) { "${it.groupValues[1]}${xml(appName)}${it.groupValues[2]}" }
        replaceOnce(root, SETTINGS_GRADLE, ROOT_PROJECT_NAME) { "${it.groupValues[1]}${spec.repoName}${it.groupValues[2]}" }
        for (doc in listOf("README.md", "CLAUDE.md")) {
            val title = Regex("^# ${Regex.escape(template.displayName)}\\b")
            replaceOnce(root, doc, title) { "# ${appName.replace("\n", " ")}" }
        }
    }

    /** Fails if anything still points at the template's package (a missed file type or dir). */
    fun leftovers(root: File, packageName: String): List<String> {
        val oldPath = "/${template.packageName.replace('.', '/')}/"
        val newPath = "/${packageName.replace('.', '/')}/"
        // The new package may extend the old one (`com.shroudlabs.hello.mine`), so mask it first.
        fun stillOld(text: String) = oldPackage.containsMatchIn(text.replace(packageName, ""))
        return root.walkTopDown()
            .onEnter { it.name !in SKIPPED_DIRS }
            .filter { it.isFile }
            .map { it.relativeTo(root).invariantSeparatorsPath }
            .filter { path ->
                "/$path".replace(newPath, "/").contains(oldPath) ||
                    (isText(path) && stillOld(File(root, path).readText()))
            }
            .toList()
    }

    private val oldPackage = Regex("${Regex.escape(template.packageName)}(?![A-Za-z0-9_])")

    private fun movePackageDirs(root: File, packageName: String) {
        val oldPath = template.packageName.replace('.', '/')
        val newPath = packageName.replace('.', '/')
        val sourceRoots = root.walkTopDown()
            .onEnter { it.name !in SKIPPED_DIRS }
            .filter { it.isDirectory && it.name == "kotlin" && File(it, oldPath).isDirectory }
            .toList()
        if (sourceRoots.isEmpty()) throw TemplateDriftException("No source folder for ${template.packageName}")
        for (sourceRoot in sourceRoots) {
            val oldDir = File(sourceRoot, oldPath)
            // Via a temp dir, so a new package nested inside the old one doesn't move into itself.
            val staging = File(sourceRoot, ".shroud-move")
            check(oldDir.renameTo(staging)) { "Could not move $oldDir" }
            pruneEmptyParents(oldDir.parentFile, sourceRoot)
            val newDir = File(sourceRoot, newPath)
            newDir.parentFile.mkdirs()
            check(staging.renameTo(newDir)) { "Could not move to $newDir" }
        }
    }

    private fun pruneEmptyParents(start: File, stopAt: File) {
        var dir: File? = start
        while (dir != null && dir != stopAt && dir.list()?.isEmpty() == true) {
            dir.delete()
            dir = dir.parentFile
        }
    }

    private fun rewritePackageReferences(root: File, packageName: String) {
        val oldPathRef = Regex("${Regex.escape(template.packageName.replace('.', '/'))}(?=/)")
        val newPath = packageName.replace('.', '/')
        root.walkTopDown()
            .onEnter { it.name !in SKIPPED_DIRS }
            .filter { it.isFile && isText(it.name) }
            .forEach { file ->
                val text = file.readText()
                val updated = text
                    .replace(oldPackage, Regex.escapeReplacement(packageName))
                    .replace(oldPathRef, Regex.escapeReplacement(newPath))
                if (updated != text) file.writeText(updated)
            }
    }

    private fun replaceOnce(root: File, path: String, anchor: Regex, transform: (MatchResult) -> CharSequence) {
        val file = File(root, path)
        if (!file.isFile) throw TemplateDriftException("Missing $path")
        val text = file.readText()
        val matches = anchor.findAll(text).count()
        if (matches != 1) throw TemplateDriftException("Expected one match for ${anchor.pattern} in $path, found $matches")
        file.writeText(anchor.replace(text, transform))
    }

    private fun isText(name: String): Boolean =
        name.substringAfterLast('/') in TEXT_NAMES || name.substringAfterLast('.', "") in TEXT_EXTENSIONS

    private fun xml(value: String): String = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** Android string resources also treat quotes, backslashes and leading `@`/`?` specially. */
    private fun androidString(value: String): String {
        val escaped = xml(value.replace("\\", "\\\\")).replace("&quot;", "\\\"").replace("'", "\\'")
        return if (escaped.startsWith("@") || escaped.startsWith("?")) "\\$escaped" else escaped
    }

    private companion object {
        const val ANDROID_STRINGS = "androidApp/src/main/res/values/strings.xml"
        const val IOS_INFO_PLIST = "iosApp/iosApp/Info.plist"
        const val SETTINGS_GRADLE = "settings.gradle.kts"
        val APP_NAME_RESOURCE = Regex("""(<string name="app_name">)[^<]*(</string>)""")
        val DISPLAY_NAME_PLIST = Regex("""(<key>CFBundleDisplayName</key>\s*<string>)[^<]*(</string>)""")
        val ROOT_PROJECT_NAME = Regex("""(rootProject\.name\s*=\s*")[^"]*(")""")
        val SKIPPED_DIRS = setOf(".git", ".gradle", "build", ".idea", ".kotlin")
        val TEXT_EXTENSIONS = setOf(
            "kt", "kts", "java", "xml", "yaml", "yml", "md", "json", "toml", "properties",
            "xcconfig", "pbxproj", "plist", "swift", "pro", "txt", "gradle",
        )
        val TEXT_NAMES = setOf(".gitignore", "Podfile")
    }
}
