package com.shroudlabs.shroud.engine.runtime.render

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import com.shroudlabs.shroud.core.domain.NodeId
import com.shroudlabs.shroud.core.domain.NodeSelection
import com.shroudlabs.shroud.engine.runtime.ast.Span

/**
 * Bounds of every drawn node relative to the preview root, so a tap can be mapped back to source.
 * Main thread only (layout callbacks and hit tests).
 */
class NodeTracker {
    private class Entry(val span: Span, val id: String?, var bounds: Rect)

    private val entries = HashMap<Any, Entry>()
    private var root: LayoutCoordinates? = null

    internal fun setRoot(coordinates: LayoutCoordinates) {
        root = coordinates
    }

    internal fun update(token: Any, span: Span, id: String?, coordinates: LayoutCoordinates) {
        val r = root?.takeIf { it.isAttached } ?: return
        if (!coordinates.isAttached) return
        val bounds = r.localBoundingBoxOf(coordinates, clipBounds = false)
        entries.getOrPut(token) { Entry(span, id, bounds) }.bounds = bounds
    }

    internal fun remove(token: Any) {
        entries.remove(token)
    }

    /** The smallest node under [point]; on equal size the innermost (shortest) source span wins. */
    fun hitTest(point: Offset): NodeSelection? {
        val hit = entries.values
            .filter { it.bounds.contains(point) }
            .minWithOrNull(compareBy<Entry>({ it.bounds.width * it.bounds.height }, { it.span.length }))
            ?: return null
        return NodeSelection(NodeId(hit.id ?: "src:${hit.span.label()}"), hit.span.toSourceRange())
    }

    fun boundsOf(id: NodeId): Rect? = entries.values.firstOrNull { it.id == id.value }?.bounds
}
