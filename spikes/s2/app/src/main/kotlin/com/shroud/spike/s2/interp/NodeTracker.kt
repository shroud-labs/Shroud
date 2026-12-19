package com.shroud.spike.s2.interp

import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.shroud.spike.s2.ast.SourceRange

/** Records each rendered node's bounds so a tap in select mode maps back to its source range. */
class NodeTracker {
    private val bounds = HashMap<SourceRange, Rect>()

    fun track(range: SourceRange): Modifier = Modifier.onGloballyPositioned { bounds[range] = it.boundsInRoot() }

    fun boundsOf(range: SourceRange): Rect? = bounds[range]

    /**
     * The smallest node containing the point wins, so nested children beat their parents. A wrapper
     * with the same bounds as its only child (Row { Text }) ties; the shorter source range is the inner node.
     */
    fun hit(pointInRoot: Offset): SourceRange? =
        bounds.entries
            .filter { it.value.contains(pointInRoot) }
            .minWithOrNull(
                compareBy<Map.Entry<SourceRange, Rect>> { it.value.width * it.value.height }
                    .thenBy { it.key.endOffset - it.key.startOffset },
            )
            ?.key

    fun clear() = bounds.clear()
}
