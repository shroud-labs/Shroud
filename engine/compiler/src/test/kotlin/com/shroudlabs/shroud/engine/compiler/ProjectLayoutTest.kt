package com.shroudlabs.shroud.engine.compiler

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ProjectLayoutTest {
    @Test
    fun readsIncludesIgnoringComments() {
        val settings = "include(\":a\")\ninclude(\":b:c\", \"d\") // x\n// include(\":e\")"
        assertEquals(listOf(":a", ":b:c", ":d"), ProjectLayout.includes(settings))
    }

    @Test
    fun ordersModulesByDependencyAndSkipsAndroidApps() {
        val fixture = ProjectFixture().twoModules()
        val layout = assertIs<LayoutResult.Ok>(ProjectLayout.read(fixture.root))
        assertEquals(listOf(":shared", ":composeApp"), layout.modules.map { it.name })
        val shared = layout.modules.first()
        assertEquals(listOf(File(fixture.root, "shared/src/commonMain/kotlin")), shared.commonRoots)
        assertEquals(listOf(File(fixture.root, "shared/src/androidMain/kotlin")), shared.platformRoots)
        assertEquals(listOf(":shared"), layout.modules.last().dependsOn)
    }

    @Test
    fun mapsTypeSafeAccessorsAndProjectCalls() {
        val build = "implementation(projects.sharedUi)\nimplementation(projects.core.dataLayer)\napi(project(\":legacy\"))"
        assertEquals(listOf(":legacy", ":shared-ui", ":core:data-layer"), ProjectLayout.projectDependencies(build))
    }

    @Test
    fun reportsCycles() {
        val fixture = ProjectFixture()
        fixture.write("settings.gradle.kts", "include(\":a\", \":b\")")
        fixture.write("a/build.gradle.kts", "kotlin(\"multiplatform\")\nimplementation(project(\":b\"))")
        fixture.write("b/build.gradle.kts", "kotlin(\"multiplatform\")\nimplementation(project(\":a\"))")
        fixture.write("a/src/commonMain/kotlin/A.kt", "class A")
        fixture.write("b/src/commonMain/kotlin/B.kt", "class B")
        val invalid = assertIs<LayoutResult.Invalid>(ProjectLayout.read(fixture.root))
        assertTrue("cycle" in invalid.problem)
    }

    @Test
    fun plainAndroidLibraryUsesMainSourceSet() {
        val fixture = ProjectFixture()
        fixture.write("settings.gradle.kts", "include(\":lib\")")
        fixture.write("lib/build.gradle.kts", "plugins { id(\"com.android.library\") }")
        fixture.write("lib/src/main/kotlin/Lib.kt", "class Lib")
        val module = assertIs<LayoutResult.Ok>(ProjectLayout.read(fixture.root)).modules.single()
        assertEquals(false, module.isMultiplatform)
        assertEquals(listOf(File(fixture.root, "lib/src/main/kotlin")), module.platformRoots)
    }
}
