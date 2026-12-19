package com.shroud.spike.s2.ast

/** 1-based lines and columns, 0-based char offsets [start, end). */
data class SourceRange(
    val file: String,
    val startLine: Int,
    val startColumn: Int,
    val endLine: Int,
    val endColumn: Int,
    val startOffset: Int,
    val endOffset: Int,
) {
    fun label(): String =
        if (startLine == endLine) "$file:$startLine:$startColumn-$endColumn"
        else "$file:$startLine:$startColumn-$endLine:$endColumn"
}

data class KFile(val functions: List<FunDecl>)

data class FunDecl(
    val name: String,
    val isComposable: Boolean,
    val params: List<Param>,
    val body: List<Stmt>,
    val range: SourceRange,
)

data class Param(val name: String, val type: String)

sealed interface Stmt {
    val range: SourceRange
}

data class ExprStmt(val expr: Expr, override val range: SourceRange) : Stmt

data class PropDecl(
    val mutable: Boolean,
    val name: String,
    val delegated: Boolean,
    val init: Expr,
    override val range: SourceRange,
) : Stmt

/** `name = v`, `name += v`, `name++` (as `+=` 1) and friends. */
data class Assign(
    val name: String,
    val op: String,
    val value: Expr,
    override val range: SourceRange,
) : Stmt

sealed interface Expr {
    val range: SourceRange
}

data class IntLit(val value: Int, override val range: SourceRange) : Expr

data class StrLit(val parts: List<StrPart>, override val range: SourceRange) : Expr

sealed interface StrPart
data class StrText(val text: String) : StrPart
data class StrExpr(val expr: Expr) : StrPart

data class Name(val id: String, override val range: SourceRange) : Expr

data class Member(val target: Expr, val name: String, override val range: SourceRange) : Expr

data class Binary(val op: String, val left: Expr, val right: Expr, override val range: SourceRange) : Expr

data class Arg(val name: String?, val value: Expr)

data class Call(
    val callee: Expr,
    val args: List<Arg>,
    val trailing: Lambda?,
    override val range: SourceRange,
) : Expr

data class Lambda(val body: List<Stmt>, override val range: SourceRange) : Expr

class ParseException(message: String, val range: SourceRange?) : Exception(message)
