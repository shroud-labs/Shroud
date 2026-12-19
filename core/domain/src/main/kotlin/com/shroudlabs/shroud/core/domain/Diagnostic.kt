package com.shroudlabs.shroud.core.domain

data class Diagnostic(
    val severity: Severity,
    val message: String,
    val range: SourceRange?,
)

enum class Severity { Error, Warning }

val List<Diagnostic>.hasErrors: Boolean get() = any { it.severity == Severity.Error }
