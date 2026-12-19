package com.shroudlabs.shroud.engine.preview

import android.graphics.Rect
import android.view.View
import android.view.ViewGroup
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull

/**
 * Reads the wrapped app's semantics tree in `:preview` (main thread only). The template's
 * `Modifier.shroudId` stores its ID under a semantics key named [SHROUD_ID_KEY]; the key object
 * lives in the app's own code, so it is matched by name.
 */
internal object SemanticsProbe {
    const val SHROUD_ID_KEY = "ShroudId"

    /** The deepest node under (x, y) that has a shroudId, or its nearest ancestor that has one. */
    fun hitTest(view: View, x: Float, y: Float): PreviewSelection? {
        val root = view.composeRoot()?.semanticsOwner?.unmergedRootSemanticsNode ?: return null
        return hit(root, Offset(x, y), inherited = null)
    }

    fun describe(view: View): List<PreviewNode> {
        val root = view.composeRoot()?.semanticsOwner?.unmergedRootSemanticsNode ?: return emptyList()
        val out = mutableListOf<PreviewNode>()
        collect(root, out)
        return out
    }

    private fun hit(node: SemanticsNode, point: Offset, inherited: PreviewSelection?): PreviewSelection? {
        if (!node.boundsInRoot.contains(point)) return null
        val own = node.shroudId()?.let { PreviewSelection(it, node.rect()) } ?: inherited
        // Later children draw on top, so they win a tap.
        for (child in node.children.asReversed()) {
            hit(child, point, own)?.let { return it }
        }
        return own
    }

    private fun collect(node: SemanticsNode, out: MutableList<PreviewNode>) {
        val config = node.config
        val text = config.getOrNull(SemanticsProperties.Text)?.joinToString(" ") { it.text }
            ?: config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString(" ")
        val clickable = config.getOrNull(SemanticsActions.OnClick) != null
        val id = node.shroudId()
        if (text != null || clickable || id != null) out += PreviewNode(id, text, clickable, node.rect())
        node.children.forEach { collect(it, out) }
    }

    private fun SemanticsNode.shroudId(): String? =
        config.firstOrNull { it.key.name == SHROUD_ID_KEY }?.value as? String

    private fun SemanticsNode.rect(): Rect = boundsInRoot.let {
        Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt())
    }

    private fun View.composeRoot(): RootForTest? {
        if (this is RootForTest) return this
        if (this is ViewGroup) {
            for (i in 0 until childCount) getChildAt(i).composeRoot()?.let { return it }
        }
        return null
    }
}
