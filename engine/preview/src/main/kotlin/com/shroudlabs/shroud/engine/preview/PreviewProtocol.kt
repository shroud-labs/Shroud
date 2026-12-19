package com.shroudlabs.shroud.engine.preview

import android.graphics.Rect
import android.os.Bundle
import android.os.IBinder
import android.view.SurfaceControlViewHost.SurfacePackage
import androidx.core.os.BundleCompat
import com.shroudlabs.shroud.engine.workspace.EntryPoint

/**
 * Bundle encoding of the `:preview` binder calls. Dex goes as file paths (binder transactions are
 * capped at 1 MB); the service reads the bytes into memory and never loads a dex file.
 */
internal object PreviewProtocol {
    private const val GENERATION = "generation"
    private const val DEX = "dex"
    private const val ENTRY_CLASS = "entryClass"
    private const val ENTRY_METHOD = "entryMethod"
    private const val RESOURCES = "resources"
    private const val PROVIDERS = "providers"
    private const val HOST_TOKEN = "hostToken"
    private const val DISPLAY_ID = "displayId"
    private const val WIDTH = "width"
    private const val HEIGHT = "height"
    private const val DATA_DIR = "dataDir"
    private const val PREFS_PREFIX = "prefsPrefix"
    private const val PACKAGE = "package"
    private const val ERROR = "error"
    private const val SHROUD_ID = "shroudId"
    private const val BOUNDS = "bounds"
    private const val NODES = "nodes"
    private const val TEXT = "text"
    private const val CLICKABLE = "clickable"

    class RenderRequest(
        val generation: Int,
        val dexPaths: List<String>,
        val entry: EntryPoint,
        val resources: String?,
        val providers: List<String>,
        val hostToken: IBinder,
        val displayId: Int,
        val width: Int,
        val height: Int,
        val dataDir: String,
        val prefsPrefix: String,
    )

    fun encode(r: RenderRequest) = Bundle().apply {
        putInt(GENERATION, r.generation)
        putStringArrayList(DEX, ArrayList(r.dexPaths))
        putString(ENTRY_CLASS, r.entry.className)
        putString(ENTRY_METHOD, r.entry.methodName)
        putString(RESOURCES, r.resources)
        putStringArrayList(PROVIDERS, ArrayList(r.providers))
        putBinder(HOST_TOKEN, r.hostToken)
        putInt(DISPLAY_ID, r.displayId)
        putInt(WIDTH, r.width)
        putInt(HEIGHT, r.height)
        putString(DATA_DIR, r.dataDir)
        putString(PREFS_PREFIX, r.prefsPrefix)
    }

    fun renderRequest(b: Bundle) = RenderRequest(
        generation = b.getInt(GENERATION),
        dexPaths = b.getStringArrayList(DEX).orEmpty(),
        entry = EntryPoint(b.getString(ENTRY_CLASS)!!, b.getString(ENTRY_METHOD)!!),
        resources = b.getString(RESOURCES),
        providers = b.getStringArrayList(PROVIDERS).orEmpty(),
        hostToken = b.getBinder(HOST_TOKEN)!!,
        displayId = b.getInt(DISPLAY_ID),
        width = b.getInt(WIDTH),
        height = b.getInt(HEIGHT),
        dataDir = b.getString(DATA_DIR)!!,
        prefsPrefix = b.getString(PREFS_PREFIX)!!,
    )

    sealed interface Rendered {
        val generation: Int

        class Shown(override val generation: Int, val surface: SurfacePackage) : Rendered

        /** Setup failed before any app code ran (entry class or method missing, bad dex). */
        class Error(override val generation: Int, val detail: String) : Rendered
    }

    fun shown(generation: Int, surface: SurfacePackage) = Bundle().apply {
        putInt(GENERATION, generation)
        putParcelable(PACKAGE, surface)
    }

    fun error(generation: Int, detail: String) = Bundle().apply {
        putInt(GENERATION, generation)
        putString(ERROR, detail)
    }

    fun rendered(b: Bundle): Rendered {
        b.classLoader = SurfacePackage::class.java.classLoader
        val generation = b.getInt(GENERATION)
        val surface = BundleCompat.getParcelable(b, PACKAGE, SurfacePackage::class.java)
        return if (surface != null) Rendered.Shown(generation, surface) else Rendered.Error(generation, b.getString(ERROR).orEmpty())
    }

    fun node(node: PreviewNode) = Bundle().apply {
        putString(SHROUD_ID, node.shroudId)
        putString(TEXT, node.text)
        putBoolean(CLICKABLE, node.clickable)
        putIntArray(BOUNDS, node.bounds.toArray())
    }

    fun node(b: Bundle) = PreviewNode(
        shroudId = b.getString(SHROUD_ID),
        text = b.getString(TEXT),
        clickable = b.getBoolean(CLICKABLE),
        bounds = b.getIntArray(BOUNDS)!!.toRect(),
    )

    fun selection(hit: PreviewSelection?) = Bundle().apply {
        hit?.let {
            putString(SHROUD_ID, it.shroudId)
            putIntArray(BOUNDS, it.bounds.toArray())
        }
    }

    fun selection(b: Bundle): PreviewSelection? {
        val id = b.getString(SHROUD_ID) ?: return null
        return PreviewSelection(id, b.getIntArray(BOUNDS)!!.toRect())
    }

    fun nodes(nodes: List<PreviewNode>) = Bundle().apply {
        putParcelableArrayList(NODES, ArrayList(nodes.map(::node)))
    }

    fun nodes(b: Bundle): List<PreviewNode> =
        BundleCompat.getParcelableArrayList(b, NODES, Bundle::class.java).orEmpty().map(::node)

    private fun Rect.toArray() = intArrayOf(left, top, right, bottom)

    private fun IntArray.toRect() = Rect(this[0], this[1], this[2], this[3])
}

/** A tap in select mode: the nearest node with a `shroudId`, in surface pixels. */
data class PreviewSelection(val shroudId: String, val bounds: Rect)

/** One semantics node of the running app, in surface pixels. */
data class PreviewNode(
    val shroudId: String?,
    val text: String?,
    val clickable: Boolean,
    val bounds: Rect,
)
