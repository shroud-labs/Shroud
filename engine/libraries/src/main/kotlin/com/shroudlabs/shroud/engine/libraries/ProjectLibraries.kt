package com.shroudlabs.shroud.engine.libraries

import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.workspace.Workspace
import io.ktor.client.HttpClient
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import java.io.File
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** What a project needs from outside the platform before it can compile. */
sealed interface LibrarySetup {
    /**
     * Jars to compile against and dex, in resolution order. Empty when the platform has everything.
     * [providers]: `ContentProvider` classes the libraries' manifests declare; a real build would
     * start them with the app, so the preview starts them before the entry composable.
     */
    data class Ready(val jars: List<File>, val providers: List<String> = emptyList()) : LibrarySetup

    data class Blocked(val problems: List<LibraryProblem>) : LibrarySetup

    /** A repository couldn't be reached and something wasn't downloaded yet. */
    data class DownloadFailed(val detail: String) : LibrarySetup
}

/**
 * Gets the libraries a project declares that Shroud doesn't bundle: resolved from Maven Central
 * and Google Maven, downloaded once into a shared cache, and listed per project in
 * `<project>/build/libraries.json` so later compiles need no network. Runs in the main process;
 * dexing happens in `:compiler`.
 */
class ProjectLibraries internal constructor(
    private val workspace: Workspace,
    private val storage: ProjectStorage,
    private val platform: () -> PlatformManifest,
    private val store: LibraryStore,
    private val ioDispatcher: CoroutineDispatcher,
) {
    constructor(
        workspace: Workspace,
        storage: ProjectStorage,
        platform: PlatformManifestSource,
        cacheDir: File,
        engine: HttpClientEngine,
        ioDispatcher: CoroutineDispatcher,
    ) : this(workspace, storage, platform::load, LibraryStore(cacheDir, httpClient(engine)), ioDispatcher)

    suspend fun prepare(projectId: ProjectId, offline: Boolean = false): LibrarySetup = withContext(ioDispatcher) {
        val checkout = workspace.checkoutDir(projectId)
        prepare(projectId, AppBuildReader.read(checkout, workspace.index(projectId).files.map { it.path }), offline)
    }

    internal suspend fun prepare(projectId: ProjectId, build: AppBuild, offline: Boolean = false): LibrarySetup =
        withContext(ioDispatcher) {
            store.prepare(build.libraries, platform(), File(storage.projectDir(projectId), "build/$MANIFEST"), offline)
        }

    private companion object {
        const val MANIFEST = "libraries.json"

        fun httpClient(engine: HttpClientEngine) = HttpClient(engine) {
            expectSuccess = false
            install(HttpTimeout) {
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
        }
    }
}
