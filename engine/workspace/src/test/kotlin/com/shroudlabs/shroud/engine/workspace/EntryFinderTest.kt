package com.shroudlabs.shroud.engine.workspace

import java.io.File
import kotlin.io.path.createTempDirectory
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class EntryFinderTest {
    private val root = createTempDirectory("entry").toFile()

    @AfterTest
    fun cleanUp() {
        root.deleteRecursively()
    }

    private fun write(path: String, text: String) = File(root, path).apply {
        parentFile.mkdirs()
        writeText(text)
    }

    private val app = """
        package com.example.hello

        import androidx.compose.runtime.Composable

        @Composable
        fun App() {
        }
    """.trimIndent()

    @Test
    fun detectsTheImportedSetContentCall() {
        write("composeApp/src/commonMain/kotlin/com/example/hello/App.kt", app)
        write(
            "androidApp/src/main/kotlin/com/example/hello/android/MainActivity.kt",
            "package com.example.hello.android\nimport com.example.hello.App\nclass MainActivity { fun onCreate() { setContent {\n  App()\n } } }",
        )
        val found = assertIs<EntryResult.Found>(EntryFinder.find(root))
        assertEquals(EntryPoint("com.example.hello.AppKt", "App"), found.entry)
        assertEquals(EntryResult.Source.MainActivity, found.source)
    }

    @Test
    fun samePackageCallNeedsNoImport() {
        write("composeApp/src/commonMain/kotlin/com/example/hello/App.kt", app)
        write("composeApp/src/androidMain/kotlin/com/example/hello/MainActivity.kt", "package com.example.hello\nfun x() = setContent { App() }")
        val found = assertIs<EntryResult.Found>(EntryFinder.find(root))
        assertEquals("com.example.hello.AppKt", found.entry.className)
    }

    @Test
    fun shroudYamlEntryWinsAndIgnoresTheIndentedPreviewEntry() {
        write("shroud.yaml", "version: 1\npreview:\n  entry: HomePreview\nentry: com.example.hello.Root # main screen\n")
        write("composeApp/src/commonMain/kotlin/com/example/hello/Root.android.kt", app.replace("fun App()", "fun Root()"))
        write("androidApp/src/main/kotlin/MainActivity.kt", "package com.example.hello\nfun x() = setContent { App() }")
        val found = assertIs<EntryResult.Found>(EntryFinder.find(root))
        assertEquals(EntryPoint("com.example.hello.Root_androidKt", "Root"), found.entry)
        assertEquals(EntryResult.Source.ShroudYaml, found.source)
    }

    @Test
    fun shroudYamlFileAndFunction() {
        write("shroud.yaml", "version: 2\nentry:\n  file: composeApp/src/commonMain/kotlin/Root.kt\n  function: Root\n")
        write("composeApp/src/commonMain/kotlin/Root.kt", app.replace("fun App()", "fun Root()"))
        write("androidApp/src/main/kotlin/MainActivity.kt", "package com.example.hello\nfun x() = setContent { App() }")
        val found = assertIs<EntryResult.Found>(EntryFinder.find(root))
        assertEquals(EntryPoint("com.example.hello.RootKt", "Root"), found.entry)
        assertEquals(EntryResult.Source.ShroudYaml, found.source)
    }

    @Test
    fun shroudYamlFileMustExistInsideSharedSources() {
        write("composeApp/src/commonMain/kotlin/com/example/hello/App.kt", app)
        write("androidApp/src/main/kotlin/App.kt", app)
        listOf(
            "composeApp/src/commonMain/kotlin/Missing.kt" to "does not exist",
            "../outside/App.kt" to "inside the project",
            "androidApp/src/main/kotlin/App.kt" to "commonMain or androidMain",
            "composeApp/src/commonMain/kotlin/com/example/hello/App.kt\n  function: Other" to "no parameterless",
        ).forEach { (file, detail) ->
            val function = if ("function:" in file) "" else "\n  function: App"
            write("shroud.yaml", "version: 2\nentry:\n  file: $file$function\n")
            val result = assertIs<EntryResult.NotFound>(EntryFinder.find(root), file)
            assertTrue(detail in result.detail, "$detail in ${result.detail}")
        }
    }

    @Test
    fun missingOrInvalidShroudYamlFallsBackToSetContent() {
        write("composeApp/src/commonMain/kotlin/com/example/hello/App.kt", app)
        write("androidApp/src/main/kotlin/MainActivity.kt", "package com.example.hello\nfun x() = setContent { App() }")
        assertEquals(EntryResult.Source.MainActivity, assertIs<EntryResult.Found>(EntryFinder.find(root)).source)
        write("shroud.yaml", "version: 9\n")
        assertEquals(EntryResult.Source.MainActivity, assertIs<EntryResult.Found>(EntryFinder.find(root)).source)
    }

    @Test
    fun legacyTemplateEntryInTheDefaultPackage() {
        write("shared/src/androidMain/kotlin/main.android.kt", "import androidx.compose.runtime.Composable\n\n@Composable fun MainView() = App()")
        write("androidApp/src/androidMain/kotlin/com/myapplication/MainActivity.kt", "package com.myapplication\n\nimport MainView\n\nclass A { fun f() { setContent {\n    MainView()\n } } }")
        val found = assertIs<EntryResult.Found>(EntryFinder.find(root))
        assertEquals(EntryPoint("Main_androidKt", "MainView"), found.entry)
    }

    @Test
    fun honoursJvmName() {
        write("composeApp/src/commonMain/kotlin/App.kt", "@file:JvmName(\"Entry\")\npackage com.example.hello\n\nfun App() {}")
        write("androidApp/src/main/kotlin/MainActivity.kt", "package com.example.hello\nfun x() = setContent { App() }")
        assertEquals("com.example.hello.Entry", assertIs<EntryResult.Found>(EntryFinder.find(root)).entry.className)
    }

    @Test
    fun rejectsEntriesWithParametersOrOutsideSharedSources() {
        write("composeApp/src/commonMain/kotlin/com/example/hello/App.kt", "package com.example.hello\nfun App(name: String) {}")
        write("androidApp/src/main/kotlin/com/example/hello/Other.kt", "package com.example.hello\nfun App() {}")
        write("androidApp/src/main/kotlin/MainActivity.kt", "package com.example.hello\nfun x() = setContent { App() }")
        assertIs<EntryResult.NotFound>(EntryFinder.find(root))
    }

    @Test
    fun reportsMissingSetContent() {
        write("composeApp/src/commonMain/kotlin/com/example/hello/App.kt", app)
        assertIs<EntryResult.NotFound>(EntryFinder.find(root))
    }

    @Test
    fun facadeNames() {
        assertEquals("AppKt", EntryFinder.facadeName("App.kt"))
        assertEquals("MainKt", EntryFinder.facadeName("main.kt"))
        assertEquals("App_androidKt", EntryFinder.facadeName("App.android.kt"))
    }
}
