package com.shroudlabs.shroud.engine.workspace

import java.io.File
import java.nio.file.Files
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue

class TemplateInstallerTest {
    private val temp = Files.createTempDirectory("installer").toFile()
    private val checkout = File(temp, "project/checkout")
    private val installer = TemplateInstaller(TemplateSpec.HelloWorld)
    private val spec = NewProjectSpec(appName = "Moje \"Appka\" & co's", packageName = "cz.jana.appka", repoName = "moje-appka")

    @AfterTest
    fun cleanUp() {
        temp.deleteRecursively()
    }

    private fun read(path: String) = File(checkout, path).readText()

    @Test
    fun createsRenamedValidCheckout() {
        checkout.parentFile.mkdirs()
        val result = assertIs<BootstrapResult.Created>(installer.install(TemplateFixture.zip(File(temp, "t.zip")), checkout, spec))

        assertEquals(TemplateFixture.COMMIT, result.templateCommit)
        assertEquals(EntryRef("composeApp/src/commonMain/kotlin/cz/jana/appka/App.kt", "App"), result.config.entry)
        assertTrue(File(checkout, "androidApp/src/main/kotlin/cz/jana/appka/MainActivity.kt").isFile)
        assertTrue(File(checkout, "composeApp/src/iosMain/kotlin/cz/jana/appka/MainViewController.kt").isFile)
        assertFalse(File(checkout, "composeApp/src/commonMain/kotlin/com").exists())
        assertTrue(read("composeApp/src/commonMain/kotlin/cz/jana/appka/App.kt").contains("import cz.jana.appka.designsystem.HelloTheme"))
        assertTrue(read("composeApp/build.gradle.kts").contains("namespace = \"cz.jana.appka.shared\""))
        assertTrue(read("androidApp/build.gradle.kts").contains("applicationId = \"cz.jana.appka\""))
        assertTrue(read("iosApp/Configuration/Config.xcconfig").contains("PRODUCT_BUNDLE_IDENTIFIER=cz.jana.appka\n"))
        assertTrue(read("iosApp/Configuration/Config.xcconfig").contains("PRODUCT_NAME=Hello"))
        assertTrue(read("androidApp/src/main/res/values/strings.xml").contains("""<string name="app_name">Moje \"Appka\" &amp; co\'s</string>"""))
        assertTrue(read("iosApp/iosApp/Info.plist").contains("<string>Moje &quot;Appka&quot; &amp; co's</string>"))
        assertTrue(read("settings.gradle.kts").startsWith("rootProject.name = \"moje-appka\""))
        assertTrue(read("README.md").startsWith("# Moje \"Appka\" & co's\n"))
        assertTrue(read("CLAUDE.md").startsWith("# Moje \"Appka\" & co's (made with Shroud)"))
        assertTrue(read("CLAUDE.md").contains("kotlin/cz/jana/appka/"))
        assertTrue(File(checkout, "gradlew").canExecute())
        assertEquals(emptyList(), CheckoutValidator.validate(checkout))
        assertFalse(File(temp, "project/checkout.staging").exists())
    }

    @Test
    fun handlesPackageNestedInTemplatePackage() {
        checkout.parentFile.mkdirs()
        val nested = spec.copy(packageName = "com.shroudlabs.hello.mine")
        val result = assertIs<BootstrapResult.Created>(installer.install(TemplateFixture.zip(File(temp, "t.zip")), checkout, nested))
        assertEquals("composeApp/src/commonMain/kotlin/com/shroudlabs/hello/mine/App.kt", result.config.entry?.file)
        assertTrue(read("composeApp/src/commonMain/kotlin/com/shroudlabs/hello/mine/App.kt").startsWith("package com.shroudlabs.hello.mine\n"))
        assertFalse(File(checkout, "composeApp/src/commonMain/kotlin/com/shroudlabs/hello/App.kt").exists())
    }

    @Test
    fun templateDriftLeavesNothingBehind() {
        checkout.parentFile.mkdirs()
        val drifted = TemplateFixture.files.minus("androidApp/src/main/res/values/strings.xml").mapKeys { TemplateFixture.PREFIX + it.key }
        val result = installer.install(TemplateFixture.zip(File(temp, "t.zip"), entries = drifted), checkout, spec)
        assertTrue(assertIs<BootstrapResult.TemplateUnusable>(result).detail.contains("strings.xml"))
        assertFalse(checkout.exists())
        assertFalse(File(temp, "project/checkout.staging").exists())
    }

    @Test
    fun brokenConfigIsReported() {
        checkout.parentFile.mkdirs()
        val broken = TemplateFixture.files.plus("shroud.yaml" to "version: 3\n").mapKeys { TemplateFixture.PREFIX + it.key }
        val result = installer.install(TemplateFixture.zip(File(temp, "t.zip"), entries = broken), checkout, spec)
        assertIs<BootstrapResult.TemplateUnusable>(result)
        assertFalse(checkout.exists())
    }

    @Test
    fun missingEntryIsReported() {
        checkout.parentFile.mkdirs()
        val noApp = TemplateFixture.files
            .plus("composeApp/src/commonMain/kotlin/com/shroudlabs/hello/App.kt" to "package com.shroudlabs.hello\n")
            .mapKeys { TemplateFixture.PREFIX + it.key }
        val result = installer.install(TemplateFixture.zip(File(temp, "t.zip"), entries = noApp), checkout, spec)
        assertTrue(assertIs<BootstrapResult.TemplateUnusable>(result).detail.contains("entry composable"))
    }
}
