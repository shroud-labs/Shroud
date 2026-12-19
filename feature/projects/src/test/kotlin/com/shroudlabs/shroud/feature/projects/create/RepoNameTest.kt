package com.shroudlabs.shroud.feature.projects.create

import com.shroudlabs.shroud.engine.workspace.NewProjectSpec
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RepoNameTest {
    @Test
    fun derivesGitHubSafeNames() {
        assertEquals("recipe-box", CreateProjectViewModel.repoNameFor("Recipe Box"))
        assertEquals("my-app-2", CreateProjectViewModel.repoNameFor("  My App #2! "))
        assertEquals("caj-s-mlekem", CreateProjectViewModel.repoNameFor("Čaj s mlékem"))
        assertEquals("", CreateProjectViewModel.repoNameFor("!!!"))
    }

    @Test
    fun derivedNamesPassSpecValidation() {
        listOf("Recipe Box", "Habit tracker 3000", "x".repeat(150)).forEach { name ->
            val repo = CreateProjectViewModel.repoNameFor(name)
            val spec = NewProjectSpec(appName = "App", packageName = "com.example.app", repoName = repo)
            assertTrue(spec.problems().isEmpty(), repo)
        }
    }
}
