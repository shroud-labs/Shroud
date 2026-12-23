package com.shroudlabs.shroud

import android.content.res.AssetManager
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.compiler.CompileOutcome
import com.shroudlabs.shroud.engine.compiler.CompilerClient
import com.shroudlabs.shroud.engine.libraries.PlatformManifestSource
import com.shroudlabs.shroud.engine.libraries.PlatformMatch
import java.io.File
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * C2 acceptance: the bundled platform manifest, and a sample app using Ktor, Koin, ViewModel,
 * Navigation 3, kotlinx-serialization, kotlinx-datetime, DataStore and material icons compiled in `:compiler`
 * against the platform jars. The sample lives in this test APK's `assets/platform-sample`.
 */
@RunWith(AndroidJUnit4::class)
class PlatformDeviceTest {
    private val koin = GlobalContext.get()
    private val storage = koin.get<ProjectStorage>()
    private val compiler = koin.get<CompilerClient>()
    private val id = ProjectId("c2-platform-test")

    @AfterTest
    fun deleteProject() = runBlocking { storage.delete(id) }

    @Test
    fun manifestListsThePlatform() {
        val manifest = koin.get<PlatformManifestSource>().load()
        Log.i(TAG, "platform: kotlin ${manifest.kotlinVersion}, ${manifest.libraries.size} modules")
        assertEquals(PlatformMatch.Provided("3.6.2"), manifest.match("io.ktor", "ktor-client-core", "3.6.2"))
        assertEquals(PlatformMatch.Provided("1.13.0"), manifest.match("org.jetbrains.compose.material3", "material3", "1.13.0"))
        assertIs<PlatformMatch.NewerThanPlatform>(manifest.match("io.insert-koin", "koin-core", "9.0.0"))
        assertEquals(PlatformMatch.NotInPlatform, manifest.match("io.coil-kt.coil3", "coil-compose", "3.0.0"))
        assertEquals(PlatformMatch.Provided("1.3.0"), manifest.match("androidx.datastore", "datastore-preferences-core", "1.3.0"))
        assertTrue(manifest.catalog.any { it.alias == "androidx.datastore.preferences" && it.version == "1.3.0" })
    }

    @Test
    fun sampleAppCompilesAgainstThePlatform() = runBlocking<Unit> {
        storage.delete(id)
        val checkout = storage.checkoutDir(id)
        copyAssets(testAssets, SAMPLE, checkout)
        val outcome = compiler.compile(id)
        Log.i(TAG, "sample: $outcome")
        val compiled = assertIs<CompileOutcome.Compiled>(outcome)
        Log.i(TAG, "sample timings: ${compiled.timings}, dex bytes=${compiled.modules.sumOf { m -> m.dexFiles.sumOf { it.length() } }}")
        assertTrue(compiled.modules.single().dexFiles.isNotEmpty())
    }

    private fun copyAssets(assets: AssetManager, path: String, to: File) {
        val children = assets.list(path).orEmpty()
        if (children.isEmpty()) {
            to.parentFile?.mkdirs()
            assets.open(path).use { input -> to.outputStream().use { input.copyTo(it) } }
        } else {
            children.forEach { copyAssets(assets, "$path/$it", File(to, it)) }
        }
    }

    private companion object {
        const val TAG = "PlatformDeviceTest"
        const val SAMPLE = "platform-sample"
        val testAssets: AssetManager = InstrumentationRegistry.getInstrumentation().context.assets
    }
}
