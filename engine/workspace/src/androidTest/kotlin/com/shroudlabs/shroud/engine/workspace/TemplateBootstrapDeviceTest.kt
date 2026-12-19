package com.shroudlabs.shroud.engine.workspace

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.ProjectId
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith

/**
 * Downloads the real template from GitHub, so it needs network. Pass
 * `-Pandroid.testInstrumentationRunnerArguments.templateRef=<branch>` to try a template branch.
 */
@RunWith(AndroidJUnit4::class)
class TemplateBootstrapDeviceTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val storage = ProjectStorage(context, Dispatchers.IO)
    private val ref = InstrumentationRegistry.getArguments().getString("templateRef") ?: TemplateSpec.HelloWorld.ref
    private val workspace = Workspace(storage, TemplateSpec.HelloWorld.copy(ref = ref), Dispatchers.IO)
    private val id = ProjectId("e1-device-test")

    @AfterTest
    fun cleanUp() = runBlocking { storage.delete(id) }

    @Test
    fun createsValidCheckoutFromTemplate() = runBlocking {
        storage.delete(id)
        val spec = NewProjectSpec(appName = "Moje Appka", packageName = "cz.example.appka", repoName = "moje-appka")

        val created = assertIs<BootstrapResult.Created>(workspace.createFromTemplate(id, spec))

        assertEquals(storage.checkoutDir(id).canonicalPath, created.checkout.canonicalPath)
        assertEquals(emptyList(), workspace.validate(id))
        val config = assertIs<ConfigResult.Valid>(workspace.config(id)).config
        assertEquals("composeApp/src/commonMain/kotlin/cz/example/appka/home/HomeContent.kt", config.preview.file)
        val index = workspace.index(id)
        assertTrue(index.kotlinSources.any { it.path == config.preview.file })
        assertTrue(index.files.none { "com/shroudlabs/hello" in it.path })
        assertTrue(File(created.checkout, "gradlew").canExecute())
        assertTrue(File(created.checkout, "androidApp/src/main/res/values/strings.xml").readText().contains(">Moje Appka<"))
        assertTrue(created.templateCommit?.length == 40)
        assertIs<BootstrapResult.AlreadyExists>(workspace.createFromTemplate(id, spec))
        println("E1 bootstrap ref=$ref commit=${created.templateCommit} files=${index.files.size}")
    }
}
