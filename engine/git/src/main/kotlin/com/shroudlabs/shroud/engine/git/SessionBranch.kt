package com.shroudlabs.shroud.engine.git

import java.text.Normalizer
import java.time.LocalDate
import java.time.format.DateTimeFormatter

internal object SessionBranch {
    const val PREFIX = "shroud/"
    private const val MAX_SLUG = 40
    private const val FALLBACK_SLUG = "change"
    private val DATE = DateTimeFormatter.ofPattern("yyyyMMdd")

    /** `shroud/<yyyyMMdd>-<slug>`, with `-2`, `-3`, … when the name is already taken. */
    fun name(date: LocalDate, slug: String, taken: Set<String>): String {
        val base = "$PREFIX${date.format(DATE)}-${slugify(slug)}"
        return generateSequence(1) { it + 1 }
            .map { if (it == 1) base else "$base-$it" }
            .first { it !in taken }
    }

    fun slugify(text: String): String {
        val ascii = Normalizer.normalize(text, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
        return ascii.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .take(MAX_SLUG)
            .trimEnd('-')
            .ifEmpty { FALLBACK_SLUG }
    }
}
