package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.RepoRef
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class GitHubRepoLinkTest {
    @Test
    fun acceptsCommonForms() {
        val expected = RepoRef("someone", "kmp-app")
        listOf(
            "https://github.com/someone/kmp-app",
            "https://github.com/someone/kmp-app.git",
            "http://www.github.com/someone/kmp-app/",
            "github.com/someone/kmp-app",
            "  GitHub.com/someone/kmp-app/tree/main/composeApp ",
            "https://github.com/someone/kmp-app?tab=readme",
            "someone/kmp-app",
        ).forEach { assertEquals(expected, GitHubRepoLink.parse(it), it) }
    }

    @Test
    fun rejectsOtherHostsAndShapes() {
        listOf(
            "",
            "kmp-app",
            "https://gitlab.com/someone/kmp-app",
            "git@github.com:someone/kmp-app.git",
            "someone/kmp-app/extra",
            "https://github.com/someone",
            "-bad/kmp-app",
            "someone/..",
            "some one/app",
        ).forEach { assertNull(GitHubRepoLink.parse(it), it) }
    }
}
