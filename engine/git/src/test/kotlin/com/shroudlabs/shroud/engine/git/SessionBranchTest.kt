package com.shroudlabs.shroud.engine.git

import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class SessionBranchTest {
    private val date = LocalDate.of(2026, 12, 19)

    @Test
    fun slugIsAsciiLowercaseAndDashed() {
        assertEquals("zmen-barvu-tlacitka", SessionBranch.slugify("  Změň barvu tlačítka! "))
        assertEquals("change", SessionBranch.slugify("!!!"))
        assertEquals("change", SessionBranch.slugify("日本語"))
        assertEquals(40, SessionBranch.slugify("a".repeat(100)).length)
        assertEquals("a".repeat(39), SessionBranch.slugify("a".repeat(39) + "-bbbb"))
    }

    @Test
    fun takenNamesGetASuffix() {
        val first = SessionBranch.name(date, "Add button", emptySet())
        assertEquals("shroud/20261219-add-button", first)
        assertEquals("shroud/20261219-add-button-2", SessionBranch.name(date, "add button", setOf(first)))
        assertEquals(
            "shroud/20261219-add-button-3",
            SessionBranch.name(date, "add button", setOf(first, "$first-2")),
        )
    }
}
