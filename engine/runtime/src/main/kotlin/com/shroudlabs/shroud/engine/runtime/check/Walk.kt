package com.shroudlabs.shroud.engine.runtime.check

import com.shroudlabs.shroud.engine.runtime.ast.Assign
import com.shroudlabs.shroud.engine.runtime.ast.Binary
import com.shroudlabs.shroud.engine.runtime.ast.Call
import com.shroudlabs.shroud.engine.runtime.ast.Expr
import com.shroudlabs.shroud.engine.runtime.ast.ExprStmt
import com.shroudlabs.shroud.engine.runtime.ast.ForStmt
import com.shroudlabs.shroud.engine.runtime.ast.IfExpr
import com.shroudlabs.shroud.engine.runtime.ast.Index
import com.shroudlabs.shroud.engine.runtime.ast.Lambda
import com.shroudlabs.shroud.engine.runtime.ast.Member
import com.shroudlabs.shroud.engine.runtime.ast.Node
import com.shroudlabs.shroud.engine.runtime.ast.PropDecl
import com.shroudlabs.shroud.engine.runtime.ast.StrExpr
import com.shroudlabs.shroud.engine.runtime.ast.StrLit
import com.shroudlabs.shroud.engine.runtime.ast.StrText
import com.shroudlabs.shroud.engine.runtime.ast.ThrowExpr
import com.shroudlabs.shroud.engine.runtime.ast.Unary
import com.shroudlabs.shroud.engine.runtime.ast.WhenExpr
import com.shroudlabs.shroud.engine.runtime.ast.WhileStmt

/** Direct children of [node], in source order. */
internal fun children(node: Node): List<Node> = when (node) {
    is ExprStmt -> listOf(node.expr)
    is PropDecl -> listOf(node.init)
    is Assign -> listOf(node.target, node.value)
    is ForStmt -> listOf(node.iterable) + node.body
    is WhileStmt -> listOf(node.condition) + node.body
    is StrLit -> node.parts.filterIsInstance<StrExpr>().map { it.expr }
    is Member -> listOf(node.target)
    is Index -> listOf(node.target, node.index)
    is Binary -> listOf(node.left, node.right)
    is Unary -> listOf(node.operand)
    is Call -> listOf(node.callee) + node.args.map { it.value } + listOfNotNull(node.trailing)
    is Lambda -> node.body
    is IfExpr -> listOf(node.condition) + node.then + node.otherwise.orEmpty()
    is WhenExpr -> listOfNotNull(node.subject) + node.branches.flatMap { it.conditions.orEmpty() + it.body }
    is ThrowExpr -> listOf(node.value)
    else -> emptyList()
}

internal fun walk(node: Node, visit: (Node) -> Unit) {
    visit(node)
    children(node).forEach { walk(it, visit) }
}

/** The text of a string literal without templates, or null. */
internal fun Expr.literalText(): String? =
    (this as? StrLit)?.parts?.takeIf { parts -> parts.all { it !is StrExpr } }?.joinToString("") {
        (it as StrText).text
    }
