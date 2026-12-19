package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.RepoRef

/** Reads what a user pastes to point at a repo: a github.com link, with or without scheme, or `owner/repo`. */
object GitHubRepoLink {
    private val OWNER = Regex("[A-Za-z0-9](?:[A-Za-z0-9-]{0,38})")
    private val NAME = Regex("[A-Za-z0-9._-]{1,100}")
    private val HOST_PREFIX = Regex("^(?:https?://)?(?:www\\.)?github\\.com/", RegexOption.IGNORE_CASE)

    fun parse(input: String): RepoRef? {
        val text = input.trim()
        val path = when {
            HOST_PREFIX.containsMatchIn(text) -> text.replace(HOST_PREFIX, "")
            "://" in text || text.startsWith("git@") -> return null
            else -> text
        }
        val segments = path.substringBefore('?').substringBefore('#').trimEnd('/').split('/')
        if (segments.size < 2) return null
        // Plain `owner/repo` must be exactly two segments; links may go deeper (`/tree/main`).
        if (!HOST_PREFIX.containsMatchIn(text) && segments.size != 2) return null
        val owner = segments[0]
        val name = segments[1].removeSuffix(".git")
        if (!OWNER.matches(owner) || !NAME.matches(name) || name == "." || name == "..") return null
        return RepoRef(owner, name)
    }
}
