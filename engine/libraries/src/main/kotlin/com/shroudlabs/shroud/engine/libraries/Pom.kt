package com.shroudlabs.shroud.engine.libraries

import java.io.StringReader
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.xml.sax.InputSource

internal data class PomRef(val group: String, val artifact: String, val version: String)

internal data class PomDependency(
    val group: String,
    val artifact: String,
    val version: String?,
    val scope: String?,
    val type: String?,
    val classifier: String?,
    val optional: Boolean,
)

/** One `pom.xml` as written, before inheritance and `${…}` interpolation. */
internal class RawPom(
    val groupId: String?,
    val artifactId: String,
    val version: String?,
    val packaging: String?,
    val parent: PomRef?,
    val properties: Map<String, String>,
    val managed: List<PomDependency>,
    val dependencies: List<PomDependency>,
)

/**
 * Maven POMs, for libraries published without Gradle module metadata. Covers what library POMs
 * use: parent inheritance, properties, `dependencyManagement` with imported BOMs. Profiles,
 * version ranges beyond a lower bound and exclusions are ignored.
 */
internal object Pom {
    private const val MAX_DEPTH = 10
    private val PROPERTY = Regex("""\$\{([^\}]+)\}""")

    fun usesGradleMetadata(text: String): Boolean = "published-with-gradle-metadata" in text

    fun parse(text: String): RawPom {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = false
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }
        val project = factory.newDocumentBuilder().parse(InputSource(StringReader(text))).documentElement
        val parent = project.child("parent")?.let { p ->
            PomRef(p.text("groupId").orEmpty(), p.text("artifactId").orEmpty(), p.text("version").orEmpty())
        }
        return RawPom(
            groupId = project.text("groupId"),
            artifactId = requireNotNull(project.text("artifactId")) { "POM without artifactId" },
            version = project.text("version"),
            packaging = project.text("packaging"),
            parent = parent,
            properties = project.child("properties")?.elements().orEmpty().associate { it.tagName to it.textContent.trim() },
            managed = project.child("dependencyManagement")?.child("dependencies")?.dependencies().orEmpty(),
            dependencies = project.child("dependencies")?.dependencies().orEmpty(),
        )
    }

    /** The runtime dependencies and the artifact file of [pom], with parents and BOMs applied. */
    suspend fun node(pom: RawPom, load: suspend (PomRef) -> RawPom?): LibraryNode {
        val effective = effective(pom, load, depth = 0)
        val dependencies = effective.dependencies
            .filter { it.scope in RUNTIME_SCOPES && !it.optional && it.classifier == null && it.type in ARTIFACT_TYPES }
            .map { d ->
                val coordinate = Coordinate(d.group, d.artifact)
                Requested(coordinate, (d.version ?: effective.managed[coordinate])?.let(::lowerBound))
            }
        val files = when (effective.packaging) {
            "pom" -> emptyList()
            "aar" -> listOf("${pom.artifactId}-${effective.version}.aar")
            else -> listOf("${pom.artifactId}-${effective.version}.jar")
        }
        return LibraryNode(dependencies, files)
    }

    private class Effective(
        val version: String,
        val packaging: String,
        val managed: Map<Coordinate, String>,
        val dependencies: List<PomDependency>,
    )

    private suspend fun effective(pom: RawPom, load: suspend (PomRef) -> RawPom?, depth: Int): Effective {
        require(depth <= MAX_DEPTH) { "POM imports nest too deep at ${pom.artifactId}" }
        val chain = mutableListOf(pom)
        while (chain.size <= MAX_DEPTH) {
            val ref = chain.last().parent ?: break
            chain += load(ref) ?: break
        }
        val group = pom.groupId ?: pom.parent?.group.orEmpty()
        val version = pom.version ?: pom.parent?.version.orEmpty()
        val properties = HashMap<String, String>()
        chain.asReversed().forEach { properties.putAll(it.properties) }
        properties += mapOf(
            "project.groupId" to group,
            "project.artifactId" to pom.artifactId,
            "project.version" to version,
            "pom.version" to version,
            "version" to version,
            "project.parent.groupId" to pom.parent?.group.orEmpty(),
            "project.parent.version" to pom.parent?.version.orEmpty(),
        )
        fun String.interpolated(): String {
            var text = this
            repeat(MAX_DEPTH) {
                val next = PROPERTY.replace(text) { properties[it.groupValues[1]] ?: it.value }
                if (next == text) return text
                text = next
            }
            return text
        }
        // `this.` matters: the locals `group` and `version` above would shadow the receiver's.
        fun PomDependency.interpolated() = copy(
            group = this.group.interpolated(),
            artifact = this.artifact.interpolated(),
            version = this.version?.interpolated(),
            scope = this.scope?.interpolated(),
            type = this.type?.interpolated(),
        )

        val managed = LinkedHashMap<Coordinate, String>()
        for (link in chain) {
            val entries = link.managed.map { it.interpolated() }
            entries.filter { it.scope != "import" }.forEach { d ->
                d.version?.let { managed.putIfAbsent(Coordinate(d.group, d.artifact), it) }
            }
            for (bom in entries.filter { it.scope == "import" && it.version != null }) {
                val raw = load(PomRef(bom.group, bom.artifact, lowerBound(bom.version!!))) ?: continue
                effective(raw, load, depth + 1).managed.forEach { (c, v) -> managed.putIfAbsent(c, v) }
            }
        }
        val dependencies = LinkedHashMap<Coordinate, PomDependency>()
        chain.asReversed().forEach { link ->
            link.dependencies.map { it.interpolated() }.forEach { dependencies[Coordinate(it.group, it.artifact)] = it }
        }
        return Effective(version, pom.packaging?.interpolated() ?: "jar", managed, dependencies.values.toList())
    }

    /** `[1.2,2.0)` → `1.2`, `[1.2]` → `1.2`; plain versions unchanged. */
    internal fun lowerBound(version: String): String {
        if (!version.startsWith("[") && !version.startsWith("(")) return version
        return version.trim('[', '(', ']', ')').substringBefore(',').trim().ifEmpty { version }
    }

    private val RUNTIME_SCOPES = setOf(null, "compile", "runtime")
    private val ARTIFACT_TYPES = setOf(null, "jar", "aar", "bundle")

    private fun Element.elements(): List<Element> =
        (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }

    private fun Element.child(name: String): Element? = elements().firstOrNull { it.tagName == name }

    private fun Element.text(name: String): String? = child(name)?.textContent?.trim()?.ifEmpty { null }

    private fun Element.dependencies(): List<PomDependency> = elements().filter { it.tagName == "dependency" }.mapNotNull { d ->
        PomDependency(
            group = d.text("groupId") ?: return@mapNotNull null,
            artifact = d.text("artifactId") ?: return@mapNotNull null,
            version = d.text("version"),
            scope = d.text("scope"),
            type = d.text("type"),
            classifier = d.text("classifier"),
            optional = d.text("optional") == "true",
        )
    }
}
