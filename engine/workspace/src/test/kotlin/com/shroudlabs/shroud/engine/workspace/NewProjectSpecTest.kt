package com.shroudlabs.shroud.engine.workspace

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NewProjectSpecTest {
    @Test
    fun acceptsPackagesValidOnAndroidAndIos() {
        listOf("com.example.app", "cz.jana.mojeappka2", "io.github.someone.todo").forEach {
            assertTrue(NewProjectSpec.isValidPackageName(it), it)
        }
    }

    @Test
    fun rejectsInvalidPackages() {
        listOf(
            "app", "Com.example.app", "com.example.my_app", "com.example.my-app", "com.2fast.app",
            "com.example.", ".com.example", "com..example", "com.example.package", "com.fun.app", "",
            "com.${"a".repeat(150)}",
        ).forEach { assertFalse(NewProjectSpec.isValidPackageName(it), it) }
    }

    @Test
    fun collectsAllProblems() {
        val spec = NewProjectSpec(appName = "  ", packageName = "nope", repoName = "-bad")
        assertEquals(
            setOf(SpecProblem.AppNameBlank, SpecProblem.PackageNameInvalid, SpecProblem.RepoNameInvalid),
            spec.problems(),
        )
        assertEquals(setOf(SpecProblem.AppNameTooLong), spec.copy(appName = "x".repeat(31), packageName = "a.b", repoName = "r").problems())
        assertEquals(setOf(SpecProblem.AppNameInvalid), NewProjectSpec("a\nb", "a.b", "r").problems())
        assertEquals(emptySet(), NewProjectSpec("Moje Appka", "cz.example.appka", "moje-appka").problems())
    }
}
