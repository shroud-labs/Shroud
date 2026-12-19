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

    /** Libraries that couldn't be found, have no Android variant or couldn't be read. */
    data class LibrariesNotFound(val libraries: List<String>) : Blocker

    /** Libraries Shroud doesn't bundle couldn't be downloaded (offline, or a repository is down). */
    data object LibrariesDownloadFailed : Blocker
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
    private val libraries: ProjectLibraries,
    private val ioDispatcher: CoroutineDispatcher,
) {
    /** Downloads the libraries Shroud doesn't bundle when that is all that is left to check. */
    suspend fun check(projectId: ProjectId): CompatibilityReport = withContext(ioDispatcher) {
        val shape = workspace.inspect(projectId)
        val root = workspace.checkoutDir(projectId)
        val paths = workspace.index(projectId).files.map { it.path }
        val build = AppBuildReader.read(root, paths)
        val manifest = platform.load()
        val needsDownload = build.libraries.any { manifest.match(it.group, it.module, it.version) == PlatformMatch.NotInPlatform }
        val worthIt = shape.isKotlinMultiplatform && shape.usesComposeMultiplatform && shape.targetsAndroid &&
            !build.usesKsp && !build.usesKapt
        val setup = if (needsDownload && worthIt) libraries.prepare(projectId, build) else null
        assess(shape, build, EntryFinder.find(root) is EntryResult.Found, manifest, setup)
    }

    internal companion object {
        fun assess(
            shape: ProjectShape,
            build: AppBuild,
            entryFound: Boolean,
            manifest: PlatformManifest,
            libraries: LibrarySetup? = null,
        ): CompatibilityReport {
            val newer = LinkedHashSet<String>()
            val missing = LinkedHashSet<String>()
            var provided = 0
            var nativeLibraries = false
            build.libraries.forEach { library ->
                when (manifest.match(library.group, library.module, library.version)) {
                    is PlatformMatch.Provided -> provided++
                    is PlatformMatch.NewerThanPlatform -> newer += library.module
                    PlatformMatch.NotInPlatform -> {}
                }
            }
            if (libraries is LibrarySetup.Blocked) {
                libraries.problems.forEach { problem ->
                    val module = problem.library.split(':').getOrElse(1) { problem.library }
                    when (problem) {
                        is LibraryProblem.NeedsNewerPlatform -> newer += module
                        is LibraryProblem.NativeCode -> nativeLibraries = true
                        else -> missing += module
                    }
                }
            }
            val newerKotlin = build.kotlinVersion
                ?.takeIf { MavenVersion.compare(it, manifest.kotlinVersion) > 0 }
                ?.let { Blocker.NewerKotlin(it, manifest.kotlinVersion) }
            val blockers = listOfNotNull(
                Blocker.NoEntry.takeUnless { entryFound },
                Blocker.KoinStartedOutsideApp.takeIf { build.startsKoinOutsideComposables },
                newerKotlin,
                Blocker.NewerLibraries(newer.toList()).takeIf { newer.isNotEmpty() },
                Blocker.AnnotationProcessing.takeIf { build.usesKsp || build.usesKapt },
                Blocker.NativeCode.takeIf { build.hasNativeCode || nativeLibraries },
                Blocker.LibrariesNotFound(missing.toList()).takeIf { missing.isNotEmpty() },
                Blocker.LibrariesDownloadFailed.takeIf { libraries is LibrarySetup.DownloadFailed },
            )
            return CompatibilityReport(shape, provided, entryFound, blockers)
        }
    }
}
