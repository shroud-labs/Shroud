package com.shroudlabs.shroud.engine.apk

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.engine.github.AppVersion
import com.shroudlabs.shroud.engine.github.DownloadResult
import com.shroudlabs.shroud.engine.github.GitHubError
import com.shroudlabs.shroud.engine.github.GitHubResult
import com.shroudlabs.shroud.engine.github.ShroudRelease
import com.shroudlabs.shroud.engine.github.ShroudReleases
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed interface UpdateState {
    data object NotChecked : UpdateState

    data object Checking : UpdateState

    data object UpToDate : UpdateState

    data class Available(val version: String, val notes: String, val sizeBytes: Long) : UpdateState

    data class Downloading(val version: String, val progress: Float) : UpdateState

    /** Android's install dialog is up, or the install is running. Success restarts Shroud. */
    data class Installing(val version: String) : UpdateState

    /** [version] is set when a newer release is known, so installing can be tried again. */
    data class Failed(val problem: UpdateProblem, val version: String?) : UpdateState
}

enum class UpdateProblem {
    Offline,

    /** GitHub refused or answered something unexpected (e.g. rate limited). */
    CheckFailed,

    /** The download didn't match the release's size or SHA-256. */
    Corrupt,

    /** The person closed Android's install dialog or didn't allow installs from Shroud. */
    Cancelled,

    /** This copy of Shroud is signed with another key (a debug or self-built one). */
    SignatureMismatch,
    NoSpace,
    InstallFailed,
}

/**
 * Checks GitHub Releases for a newer Shroud and installs it in place. Lives for the whole process
 * so Projects and Settings share one state and a download survives leaving Settings.
 */
class ShroudUpdater(
    private val releases: ShroudReleases,
    private val install: suspend (apk: File, packageName: String) -> InstallResult,
    private val installed: InstalledApp,
    private val downloadDir: File,
    private val scope: CoroutineScope,
) {
    private val log = Logger.withTag("ShroudUpdater")
    val installedVersion: String get() = installed.versionName
    private val _state = MutableStateFlow<UpdateState>(UpdateState.NotChecked)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    private var latest: ShroudRelease? = null
    private var job: Job? = null
    private var checkedOnStart = false

    /** Once per process, and never in debug builds (their key differs, so they can't update in place). */
    fun checkOnStart() {
        if (checkedOnStart || installed.isDebuggable) return
        checkedOnStart = true
        check()
    }

    fun check() {
        if (job?.isActive == true) return
        _state.value = UpdateState.Checking
        job = scope.launch {
            _state.value = when (val result = releases.latest()) {
                is GitHubResult.Failed -> UpdateState.Failed(result.error.toProblem(), latest?.version?.toString())
                is GitHubResult.Ok -> {
                    val current = AppVersion.parse(installed.versionName)
                    val release = result.value?.takeIf { current == null || it.version > current }
                    latest = release
                    log.i { "installed ${installed.versionName}, latest ${result.value?.version}" }
                    release?.toAvailable() ?: UpdateState.UpToDate
                }
            }
        }
    }

    fun install() {
        val release = latest ?: return
        if (job?.isActive == true) return
        val version = release.version.toString()
        job = scope.launch {
            downloadDir.deleteRecursively()
            val apk = File(downloadDir, "shroud-$version.apk")
            _state.value = UpdateState.Downloading(version, 0f)
            val downloaded = releases.download(release, apk) { progress ->
                _state.value = UpdateState.Downloading(version, progress)
            }
            val problem = when (downloaded) {
                DownloadResult.Done -> null
                DownloadResult.Offline -> UpdateProblem.Offline
                DownloadResult.Corrupt -> UpdateProblem.Corrupt
                DownloadResult.Failed -> UpdateProblem.CheckFailed
            }
            if (problem != null) {
                _state.value = UpdateState.Failed(problem, version)
                return@launch
            }
            _state.value = UpdateState.Installing(version)
            val result = install(apk, installed.packageName)
            apk.delete()
            _state.value = when (result) {
                is InstallResult.Installed -> UpdateState.UpToDate
                InstallResult.Cancelled -> UpdateState.Failed(UpdateProblem.Cancelled, version)
                InstallResult.Conflict -> UpdateState.Failed(UpdateProblem.SignatureMismatch, version)
                InstallResult.NoSpace -> UpdateState.Failed(UpdateProblem.NoSpace, version)
                is InstallResult.Failed -> UpdateState.Failed(UpdateProblem.InstallFailed, version)
            }
        }
    }

    private fun ShroudRelease.toAvailable() = UpdateState.Available(version.toString(), notes, apkSize)

    private fun GitHubError.toProblem() = if (this == GitHubError.Offline) UpdateProblem.Offline else UpdateProblem.CheckFailed
}

/** What Android says about the running Shroud. */
data class InstalledApp(
    val packageName: String,
    val versionName: String,
    val isDebuggable: Boolean,
)
