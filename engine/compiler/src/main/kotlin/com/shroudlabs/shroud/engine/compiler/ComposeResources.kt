package com.shroudlabs.shroud.engine.compiler

import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.Severity
import java.io.File
import java.io.IOException

/**
 * What [ComposeResources.prepare] produced: generated `Res` sources per module name, and one
 * folder with every file the app reads at run time ([assetsDir], null when there are none).
 */
internal class PreparedResources(
    val kotlinRoots: Map<String, File>,
    val assetsDir: File?,
    val problems: List<Diagnostic>,
)

/**
 * Does on the phone what the Compose Multiplatform Gradle plugin does for `composeResources/`:
 * converts strings to `.cvr`, copies drawables, fonts and files to
 * `composeResources/<package>/…`, and generates the `Res` accessors. Older apps that keep files
 * in Java resource folders (`src/commonMain/resources`, read through the class loader) and
 * Android `assets` folders are merged into the same folder, which `:preview` serves both as
 * assets and as class loader resources.
 */
internal object ComposeResources {
    private val RESOURCE_SOURCE_SETS = listOf("commonMain", "androidMain")
    private val JAVA_RESOURCE_DIRS = listOf("commonMain/resources", "androidMain/resources", "main/resources")
    private val ASSET_DIRS = listOf("androidMain/assets", "main/assets")

    fun prepare(checkout: File, modules: List<SourceModule>, outDir: File): PreparedResources {
        val assetsTmp = File(outDir, "assets.tmp").apply { deleteRecursively(); mkdirs() }
        val kotlinRoots = mutableMapOf<String, File>()
        val problems = mutableListOf<Diagnostic>()
        val rootName = rootProjectName(checkout)
        for (module in modules) {
            val buildText = File(module.dir, "build.gradle.kts").takeIf { it.isFile }?.readText().orEmpty()
            JAVA_RESOURCE_DIRS.forEach { copyTree(File(module.dir, "src/$it"), assetsTmp) }
            ASSET_DIRS.forEach { copyTree(File(module.dir, "src/$it"), assetsTmp) }
            val resourceDirs = RESOURCE_SOURCE_SETS.map { it to File(module.dir, "src/$it/composeResources") }
                .filter { (_, dir) -> dir.isDirectory }
            if (resourceDirs.isEmpty()) continue
            val config = ResClassConfig.read(buildText, rootName, module.name)
            val prefix = "composeResources/${config.packageName}/"
            val resources = mutableListOf<ResourceFile>()
            for ((sourceSet, dir) in resourceDirs) {
                scan(checkout, dir, sourceSet, prefix, assetsTmp, resources, problems)
            }
            if (config.generate) {
                val kotlinDir = File(outDir, "kotlin/${module.name.removePrefix(":").replace(':', '_')}")
                val file = File(kotlinDir, config.packageName.replace('.', '/') + "/${config.className}.kt")
                val text = ResClassWriter.write(config, prefix, resources)
                if (!file.isFile || file.readText() != text) {
                    kotlinDir.deleteRecursively()
                    file.parentFile?.mkdirs()
                    file.writeText(text)
                }
                kotlinRoots[module.name] = kotlinDir
            }
        }
        val assets = File(outDir, "assets")
        assets.deleteRecursively()
        val hasAssets = assetsTmp.walkTopDown().any { it.isFile }
        if (hasAssets && !assetsTmp.renameTo(assets)) throw IOException("could not move resources into $assets")
        assetsTmp.deleteRecursively()
        return PreparedResources(kotlinRoots, assets.takeIf { hasAssets }, problems)
    }

    private fun scan(
        checkout: File,
        dir: File,
        sourceSet: String,
        prefix: String,
        assets: File,
        into: MutableList<ResourceFile>,
        problems: MutableList<Diagnostic>,
    ) {
        for (typeDir in dir.listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }) {
            val parts = typeDir.name.split('-')
            val type = ResourceType.of(parts[0])
            val qualifiers = Qualifiers.parse(parts.drop(1))
            if (type == null || qualifiers == null) {
                problems += Diagnostic(
                    Severity.Error,
                    "Unknown resource folder '${typeDir.name}' in composeResources",
                    null,
                )
                continue
            }
            val files = typeDir.listFiles().orEmpty().filter { it.isFile && !it.name.startsWith(".") }.sortedBy { it.name }
            if (type == ResourceType.Files) {
                copyTree(typeDir, File(assets, prefix + typeDir.name))
                continue
            }
            for (file in files) {
                if (type == ResourceType.Values) {
                    if (file.extension != "xml") continue
                    val path = "${typeDir.name}/${file.nameWithoutExtension}.$sourceSet.cvr"
                    val values = try {
                        StringValues.parse(file)
                    } catch (e: Exception) {
                        problems += Diagnostic(Severity.Error, "Could not read ${file.relativeTo(checkout).invariantSeparatorsPath}: ${e.message}", null)
                        continue
                    }
                    StringValues.write(values, File(assets, prefix + path)).forEach { entry ->
                        into += ResourceFile.Value(entry, qualifiers, path)
                    }
                } else {
                    val path = "${typeDir.name}/${file.name}"
                    file.copyTo(File(assets, prefix + path), overwrite = true)
                    into += ResourceFile.Plain(type, file.nameWithoutExtension, qualifiers, path)
                }
            }
        }
    }

    private fun copyTree(from: File, to: File) {
        if (!from.isDirectory) return
        from.walkTopDown().filter { it.isFile }.forEach { file ->
            file.copyTo(File(to, file.relativeTo(from).path), overwrite = true)
        }
    }

    private fun rootProjectName(checkout: File): String {
        val settings = File(checkout, "settings.gradle.kts").takeIf { it.isFile }?.readText().orEmpty()
        return ROOT_NAME.find(settings)?.groupValues?.get(1) ?: checkout.name
    }

    private val ROOT_NAME = Regex("""rootProject\.name\s*=\s*"([^"]+)"""")
}

internal enum class ResourceType(val folder: String, val accessor: String?, val kotlinClass: String?) {
    Drawable("drawable", "drawable", "DrawableResource"),
    Font("font", "font", "FontResource"),
    Values("values", null, null),
    Files("files", null, null),
    ;

    companion object {
        fun of(folder: String): ResourceType? = entries.firstOrNull { it.folder == folder }
    }
}

/** A file in `composeResources`, or one value of a converted strings file. [path] is under the package prefix. */
internal sealed interface ResourceFile {
    val qualifiers: List<String>
    val path: String

    class Plain(val type: ResourceType, val name: String, override val qualifiers: List<String>, override val path: String) : ResourceFile

    class Value(val entry: StringEntry, override val qualifiers: List<String>, override val path: String) : ResourceFile
}

/** Folder qualifiers (`values-cs-rCZ`, `drawable-dark-xxhdpi`) as Kotlin expressions of the runtime's qualifier types. */
internal object Qualifiers {
    private val DENSITIES = mapOf(
        "ldpi" to "LDPI", "mdpi" to "MDPI", "hdpi" to "HDPI", "xhdpi" to "XHDPI", "xxhdpi" to "XXHDPI", "xxxhdpi" to "XXXHDPI",
    )
    private val LANGUAGE = Regex("[a-z]{2,3}")
    private val REGION = Regex("r([A-Z]{2})")

    /** Null when a part isn't a qualifier the runtime knows. */
    fun parse(parts: List<String>): List<String>? = parts.map { part ->
        when {
            part == "light" -> "ThemeQualifier.LIGHT"
            part == "dark" -> "ThemeQualifier.DARK"
            part in DENSITIES -> "DensityQualifier.${DENSITIES.getValue(part)}"
            LANGUAGE.matches(part) -> "LanguageQualifier(\"$part\")"
            REGION.matches(part) -> "RegionQualifier(\"${REGION.find(part)!!.groupValues[1]}\")"
            else -> return null
        }
    }
}

/** `compose.resources { … }` settings and the default package, as the Gradle plugin derives them. */
internal class ResClassConfig(
    val packageName: String,
    val className: String,
    val isPublic: Boolean,
    val generate: Boolean,
) {
    companion object {
        private val PACKAGE = Regex("""packageOfResClass\s*=\s*"([^"]+)"""")
        private val CLASS_NAME = Regex("""nameOfResClass\s*=\s*"([^"]+)"""")
        private val PUBLIC = Regex("""publicResClass\s*=\s*true""")
        private val NEVER = Regex("""generateResClass\s*=\s*never""")
        private val GROUP = Regex("""(?m)^\s*group\s*=\s*"([^"]*)"""")

        /** Gradle's default group of `:a:b` is `<root name>.a`; the plugin's package is `<group>.<module>.generated.resources`. */
        fun read(buildText: String, rootName: String, modulePath: String): ResClassConfig {
            val segments = modulePath.removePrefix(":").split(':')
            val group = GROUP.find(buildText)?.groupValues?.get(1)
                ?: (listOf(rootName) + segments.dropLast(1)).joinToString(".")
            val id = listOf(group, segments.last()).map { underscored(it.lowercase()) }.filter { it.isNotEmpty() }.joinToString(".")
            return ResClassConfig(
                packageName = PACKAGE.find(buildText)?.groupValues?.get(1) ?: "$id.generated.resources",
                className = CLASS_NAME.find(buildText)?.groupValues?.get(1) ?: "Res",
                isPublic = PUBLIC.containsMatchIn(buildText),
                generate = !NEVER.containsMatchIn(buildText),
            )
        }

        private fun underscored(text: String): String =
            text.replace('-', '_').let { if (it.firstOrNull()?.isDigit() == true) "_$it" else it }
    }
}
