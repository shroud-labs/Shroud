package com.shroudlabs.shroud.engine.libraries

import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.workspace.EntryFinder
import com.shroudlabs.shroud.engine.workspace.EntryResult
import com.shroudlabs.shroud.engine.workspace.ProjectShape
import com.shroudlabs.shroud.engine.workspace.Workspace
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Something that stops Shroud from compiling and running an app on the phone. */
sealed interface Blocker {
    /** No `@Composable` entry: no `entry:` in shroud.yaml and no `setContent { … }` in Android code. */
    data object NoEntry : Blocker

    /** The app starts Koin in shared or Android code; Shroud only runs the composable entry. */
    data object KoinStartedOutsideApp : Blocker

    /** Libraries newer than the ones Shroud bundles: the app may call code that isn't there. */
    data class NewerLibraries(val libraries: List<String>) : Blocker

    data class NewerKotlin(val requested: String, val platform: String) : Blocker

    /** KSP or kapt: annotation processors don't run on the phone. */
    data object AnnotationProcessing : Blocker

    data object NativeCode : Blocker

    /** Libraries Shroud doesn't bundle; they need a download first (C5). */
    data class NeedsDownload(val libraries: List<String>) : Blocker
}

data class CompatibilityReport(
    val shape: ProjectShape,
    /** Declared libraries Shroud bundles. */
    val providedLibraries: Int,
    val entryFound: Boolean,
    val blockers: List<Blocker>,
) {
    /** Shroud edits only Compose Multiplatform apps with an Android target; anything else is refused. */
    val isSupported: Boolean
        get() = shape.isKotlinMultiplatform && shape.usesComposeMultiplatform && shape.targetsAndroid

    /** Supported and nothing blocks compiling and running it on the phone. */
    val canRun: Boolean get() = isSupported && blockers.isEmpty()
}

/** Answers "can Shroud compile and run this app on the phone?" for a checkout, from its build files. */
class CompatibilityChecker(
    private val workspace: Workspace,
    private val platform: PlatformManifestSource,
    private val ioDispatcher: CoroutineDispatcher,
) {
    suspend fun check(projectId: ProjectId): CompatibilityReport = withContext(ioDispatcher) {
        val shape = workspace.inspect(projectId)
        val root = workspace.checkoutDir(projectId)
        val paths = workspace.index(projectId).files.map { it.path }
        assess(shape, AppBuildReader.read(root, paths), EntryFinder.find(root) is EntryResult.Found, platform.load())
    }

    internal companion object {
        fun assess(shape: ProjectShape, build: AppBuild, entryFound: Boolean, manifest: PlatformManifest): CompatibilityReport {
            val newer = mutableListOf<String>()
            val missing = mutableListOf<String>()
            var provided = 0
            build.libraries.forEach { library ->
                when (manifest.match(library.group, library.module, library.version)) {
                    is PlatformMatch.Provided -> provided++
                    is PlatformMatch.NewerThanPlatform -> newer += library.module
                    PlatformMatch.NotInPlatform -> missing += library.module
                }
            }
            val newerKotlin = build.kotlinVersion
                ?.takeIf { MavenVersion.compare(it, manifest.kotlinVersion) > 0 }
                ?.let { Blocker.NewerKotlin(it, manifest.kotlinVersion) }
            val blockers = listOfNotNull(
                Blocker.NoEntry.takeUnless { entryFound },
                Blocker.KoinStartedOutsideApp.takeIf { build.startsKoinOutsideComposables },
                newerKotlin,
                Blocker.NewerLibraries(newer).takeIf { newer.isNotEmpty() },
                Blocker.AnnotationProcessing.takeIf { build.usesKsp || build.usesKapt },
                Blocker.NativeCode.takeIf { build.hasNativeCode },
                Blocker.NeedsDownload(missing).takeIf { missing.isNotEmpty() },
            )
            return CompatibilityReport(shape, provided, entryFound, blockers)
        }
    }
}
