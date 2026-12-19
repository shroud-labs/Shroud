package com.shroud.spike.s2.parse

object FlavorParsers {
    val primary: SourceParser by lazy { PsiParser() }
    val all: List<SourceParser> by lazy { listOf(primary, HandParser()) }
}
