package com.shroudlabs.shroud.engine.runtime.check

import com.shroudlabs.shroud.core.domain.NodeId
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.Expr
import com.shroudlabs.shroud.engine.runtime.ast.KFile
import com.shroudlabs.shroud.engine.runtime.ast.Member
import com.shroudlabs.shroud.engine.runtime.ast.Name
import com.shroudlabs.shroud.engine.runtime.ast.Span

/**
 * Maps each `Modifier.shroudId("...")` literal to the span of the composable call it decorates,
 * so the agent can address a node by id without rendering it.
 */
object NodeIds {
    fun collect(files: List<KFile>): Map<NodeId, Span> {
        val out = LinkedHashMap<NodeId, Span>()
        for (fn in files.flatMap { it.functions }) {
            fn.body.forEach { stmt ->
                walk(stmt) { node ->
                    if (node is Call && node.callee is Name) {
                        node.args.forEach { arg -> idIn(arg.value)?.let { out.putIfAbsent(NodeId(it), node.span) } }
                    }
                }
            }
        }
        return out
    }

    /** Finds `shroudId("x")` along a modifier chain like `Modifier.padding(8.dp).shroudId("x")`. */
    private fun idIn(expr: Expr): String? {
        var e = expr
        while (e is Call) {
            val callee = e.callee as? Member ?: return null
            if (callee.name == "shroudId") return e.args.singleOrNull()?.value?.literalText()
            e = callee.target
        }
        return null
    }
}
