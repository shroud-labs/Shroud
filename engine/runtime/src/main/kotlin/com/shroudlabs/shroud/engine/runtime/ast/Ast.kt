package com.shroudlabs.shroud.engine.runtime.ast

import com.shroudlabs.shroud.core.domain.SourceRange

/** Lines and columns are 1-based (end column inclusive); offsets are 0-based and end-exclusive. */
data class Span(
    val file: String,
    val startOffset: Int,
    val endOffset: Int,
    val startLine: Int,
    val startColumn: Int,
    val endLine: Int,
    val endColumn: Int,
) {
    val length: Int get() = endOffset - startOffset

    fun toSourceRange(): SourceRange = SourceRange(file, startLine, startColumn, endLine, endColumn)

    fun label(): String =
        if (startLine == endLine) "$file:$startLine:$startColumn-$endColumn"
        else "$file:$startLine:$startColumn-$endLine:$endColumn"
}

data class KFile(
    val path: String,
    val functions: List<FunDecl>,
    val dataClasses: List<DataClassDecl>,
)

data class TypeRef(val text: String, val isFunction: Boolean, val span: Span)

data class Param(val name: String, val type: TypeRef, val default: Expr?, val span: Span)

data class FunDecl(
    val name: String,
    val isComposable: Boolean,
    val params: List<Param>,
    val body: List<Stmt>,
    val span: Span,
)

data class DataClassDecl(val name: String, val fields: List<Param>, val span: Span)

sealed interface Node {
    val span: Span
}

sealed interface Stmt : Node

data class ExprStmt(val expr: Expr, override val span: Span) : Stmt

data class PropDecl(
    val mutable: Boolean,
    val name: String,
    val delegated: Boolean,
    val init: Expr,
    override val span: Span,
) : Stmt

/** `x = v`, `x += v`, `x++` (as `+=` 1), `state.value = v`. [target] is a [Name] or [Member]. */
data class Assign(val target: Expr, val op: String, val value: Expr, override val span: Span) : Stmt

data class ForStmt(val variable: String, val iterable: Expr, val body: List<Stmt>, override val span: Span) : Stmt

data class WhileStmt(val condition: Expr, val body: List<Stmt>, override val span: Span) : Stmt

sealed interface Expr : Node

data class IntLit(val value: Int, override val span: Span) : Expr

data class LongLit(val value: Long, override val span: Span) : Expr

data class FloatLit(val value: Float, override val span: Span) : Expr

data class DoubleLit(val value: Double, override val span: Span) : Expr

data class BoolLit(val value: Boolean, override val span: Span) : Expr

data class StrLit(val parts: List<StrPart>, override val span: Span) : Expr

sealed interface StrPart

data class StrText(val text: String) : StrPart

data class StrExpr(val expr: Expr) : StrPart

data class Name(val id: String, override val span: Span) : Expr

data class Member(val target: Expr, val name: String, override val span: Span) : Expr

data class Index(val target: Expr, val index: Expr, override val span: Span) : Expr

data class Binary(val op: String, val left: Expr, val right: Expr, override val span: Span) : Expr

data class Unary(val op: String, val operand: Expr, override val span: Span) : Expr

data class Arg(val name: String?, val value: Expr)

data class Call(
    val callee: Expr,
    val args: List<Arg>,
    val trailing: Lambda?,
    override val span: Span,
) : Expr

data class Lambda(val params: List<String>, val body: List<Stmt>, override val span: Span) : Expr

data class IfExpr(
    val condition: Expr,
    val then: List<Stmt>,
    val otherwise: List<Stmt>?,
    override val span: Span,
) : Expr

/** `conditions == null` is the `else` branch. */
data class WhenBranch(val conditions: List<Expr>?, val body: List<Stmt>, val span: Span)

data class WhenExpr(val subject: Expr?, val branches: List<WhenBranch>, override val span: Span) : Expr

data class ThrowExpr(val value: Expr, override val span: Span) : Expr
