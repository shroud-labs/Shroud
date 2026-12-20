package com.shroudlabs.shroud.engine.apk

import java.io.StringWriter
import javax.xml.parsers.DocumentBuilderFactory
import javax.xml.transform.OutputKeys
import javax.xml.transform.TransformerFactory
import javax.xml.transform.dom.DOMSource
import javax.xml.transform.stream.StreamResult
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node

/** The values the merged manifest gets from the build file. */
data class ManifestValues(
    val namespace: String,
    val applicationId: String,
    val minSdk: Int,
    val targetSdk: Int,
    val versionCode: Int,
    val versionName: String,
)

/**
 * A small subset of AGP's manifest merger: library permissions and components are added to the
 * app's manifest, components with the same name merge their children, `tools:node="remove"` in
 * the app drops a library component, and `${applicationId}` is replaced. Other `tools:` markers
 * are dropped. Enough for AndroidX initializers (startup, profileinstaller, emoji2).
 */
object ManifestMerger {
    fun merge(app: String, libraries: List<String>, values: ManifestValues): String {
        val doc = parse(app)
        val root = doc.documentElement
        root.setAttribute("package", values.namespace)
        root.setAttributeNS(ANDROID, "android:versionCode", values.versionCode.toString())
        root.setAttributeNS(ANDROID, "android:versionName", values.versionName)
        children(root, "uses-sdk").forEach { root.removeChild(it) }
        val sdk = doc.createElement("uses-sdk").apply {
            setAttributeNS(ANDROID, "android:minSdkVersion", values.minSdk.toString())
            setAttributeNS(ANDROID, "android:targetSdkVersion", values.targetSdk.toString())
        }
        root.insertBefore(sdk, root.firstChild)
        val application = children(root, "application").firstOrNull() ?: doc.createElement("application").also { root.appendChild(it) }
        val removed = (children(application) + children(root)).filter { it.getAttributeNS(TOOLS, "node") == "remove" }
            .map { key(it, values.namespace) }.toSet()

        for (text in libraries) {
            val library = parse(text).documentElement
            val libraryPackage = library.getAttribute("package").ifEmpty { values.namespace }
            for (child in children(library)) {
                when (child.tagName) {
                    "application" -> children(child).forEach { mergeInto(doc, application, it, libraryPackage, values.namespace, removed) }
                    in TOP_LEVEL -> mergeInto(doc, root, child, libraryPackage, values.namespace, removed)
                }
            }
        }
        removed.forEach { k -> (children(application) + children(root)).filter { key(it, values.namespace) == k }.forEach { it.parentNode.removeChild(it) } }
        clean(root, values)
        return write(doc)
    }

    private fun mergeInto(
        doc: Document,
        parent: Element,
        child: Element,
        libraryPackage: String,
        appNamespace: String,
        removed: Set<String>,
    ) {
        if (child.getAttributeNS(TOOLS, "node") == "remove") return
        val imported = doc.importNode(child, true) as Element
        absoluteName(imported, libraryPackage)
        val k = key(imported, libraryPackage)
        if (k in removed) return
        val existing = children(parent, imported.tagName).firstOrNull { key(it, appNamespace) == k && it.hasAttributeNS(ANDROID, "name") }
        when {
            imported.tagName == "queries" -> parent.appendChild(imported)
            existing == null -> parent.appendChild(imported)
            else -> children(imported).forEach { grandchild ->
                val gk = key(grandchild, libraryPackage)
                if (children(existing, grandchild.tagName).none { key(it, appNamespace) == gk }) existing.appendChild(grandchild)
            }
        }
    }

    private fun absoluteName(element: Element, libraryPackage: String) {
        val name = element.getAttributeNS(ANDROID, "name")
        if (element.tagName in COMPONENTS && name.startsWith(".")) element.setAttributeNS(ANDROID, "android:name", libraryPackage + name)
    }

    private fun key(element: Element, pkg: String): String {
        val name = element.getAttributeNS(ANDROID, "name").let { if (it.startsWith(".")) pkg + it else it }
        return "${element.tagName}|$name"
    }

    /** Drops `tools:` attributes and declarations, and fills placeholders. */
    private fun clean(element: Element, values: ManifestValues) {
        val attributes = element.attributes
        for (i in attributes.length - 1 downTo 0) {
            val attribute = attributes.item(i)
            when {
                attribute.namespaceURI == TOOLS -> element.removeAttributeNode(attribute as org.w3c.dom.Attr)
                attribute.nodeName == "xmlns:tools" -> element.removeAttribute("xmlns:tools")
                else -> attribute.nodeValue = attribute.nodeValue
                    .replace("\${applicationId}", values.applicationId)
                    .replace("\${packageName}", values.applicationId)
            }
        }
        children(element).forEach { clean(it, values) }
    }

    private fun children(element: Element, tag: String? = null): List<Element> {
        val nodes = element.childNodes
        return (0 until nodes.length).map { nodes.item(it) }
            .filter { it.nodeType == Node.ELEMENT_NODE }
            .map { it as Element }
            .filter { tag == null || it.tagName == tag }
    }

    private fun parse(text: String): Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }.newDocumentBuilder().parse(text.byteInputStream())

    private fun write(doc: Document): String {
        val writer = StringWriter()
        TransformerFactory.newInstance().newTransformer().apply {
            setOutputProperty(OutputKeys.INDENT, "yes")
            setOutputProperty(OutputKeys.ENCODING, "utf-8")
        }.transform(DOMSource(doc), StreamResult(writer))
        return writer.toString()
    }

    private const val ANDROID = "http://schemas.android.com/apk/res/android"
    private const val TOOLS = "http://schemas.android.com/tools"
    private val TOP_LEVEL = setOf("uses-permission", "uses-permission-sdk-23", "uses-feature", "permission", "queries")
    private val COMPONENTS = setOf("activity", "activity-alias", "service", "receiver", "provider")
}
