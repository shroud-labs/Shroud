package com.shroudlabs.shroud.engine.libraries

/**
 * Orders Maven version strings the way Maven does for the cases libraries use: numeric segments
 * compare as numbers, and pre-release qualifiers sort before the release
 * (`1.0-alpha01 < 1.0-beta < 1.0-rc1 < 1.0 < 1.0.1`).
 */
object MavenVersion {
    fun compare(a: String, b: String): Int {
        val left = tokens(a)
        val right = tokens(b)
        for (i in 0 until maxOf(left.size, right.size)) {
            val l = left.getOrNull(i)
            val r = right.getOrNull(i)
            val result = compareTokens(l ?: padFor(r), r ?: padFor(l))
            if (result != 0) return result
        }
        return 0
    }

    private fun padFor(other: Any?): Any = if (other is Long) 0L else ""

    private fun compareTokens(l: Any, r: Any): Int = when {
        l is Long && r is Long -> l.compareTo(r)
        l is String && r is String -> compareQualifiers(l, r)
        // A number after a shared prefix is a release line; it beats a pre-release qualifier.
        l is Long -> if (rank(r as String) < RELEASE) 1 else -1
        else -> if (rank(l as String) < RELEASE) -1 else 1
    }

    private fun compareQualifiers(l: String, r: String): Int {
        val byRank = rank(l).compareTo(rank(r))
        return if (byRank != 0 || rank(l) != OTHER) byRank else l.compareTo(r)
    }

    private fun rank(qualifier: String): Int = when (qualifier) {
        "alpha", "a", "dev" -> 1
        "beta", "b" -> 2
        "milestone", "m" -> 3
        "rc", "cr" -> 4
        "snapshot" -> 5
        "", "ga", "final", "release" -> RELEASE
        "sp" -> 7
        else -> OTHER
    }

    private fun tokens(version: String): List<Any> =
        TOKEN.findAll(version.lowercase()).map { it.value.toLongOrNull() ?: it.value }.toList()

    private const val RELEASE = 6
    private const val OTHER = 8
    private val TOKEN = Regex("[0-9]+|[a-z]+")
}
