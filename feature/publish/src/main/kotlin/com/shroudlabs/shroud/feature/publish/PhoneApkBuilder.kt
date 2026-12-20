package com.shroudlabs.shroud.feature.publish

import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.apk.ApkBuildStep
import com.shroudlabs.shroud.engine.apk.ApkBuilder
import com.shroudlabs.shroud.engine.apk.ApkFailure
import com.shroudlabs.shroud.engine.apk.ApkOutcome
import com.shroudlabs.shroud.engine.apk.ApkProgress
import com.shroudlabs.shroud.engine.apk.AppInstaller
import com.shroudlabs.shroud.engine.apk.InstallResult
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class PhoneApkProblem { AppDoesNotBuild, UnsupportedDevice, LibrariesMissing, Crashed, Cancelled, Conflict, NoSpace, InstallFailed }

sealed interface PhoneApkRun {
    data object Idle : PhoneApkRun

    data class Building(val progress: ApkProgress) : PhoneApkRun

    data object Installing : PhoneApkRun

    data class Installed(val packageName: String) : PhoneApkRun

    data class Failed(val problem: PhoneApkProblem) : PhoneApkRun
}

/**
 * Create APK on the phone: builds the app as it is on this phone (saved changes), installs it as
 * its own app and opens it on request. Works offline once the app's libraries were downloaded.
 */
class PhoneApkBuilder(
    private val builder: ApkBuilder,
    private val installer: AppInstaller,
    private val scope: CoroutineScope,
) {
    private val log = Logger.withTag("PhoneApkBuilder")
    private val runs = MutableStateFlow<Map<ProjectId, PhoneApkRun>>(emptyMap())
    private val jobs = mutableMapOf<ProjectId, Job>()

    fun run(id: ProjectId): Flow<PhoneApkRun> = runs.map { it[id] ?: PhoneApkRun.Idle }.distinctUntilChanged()

    fun build(id: ProjectId) {
        if (jobs[id]?.isActive == true) return
        set(id, PhoneApkRun.Building(ApkProgress(ApkBuildStep.Preparing)))
        jobs[id] = scope.launch {
            val result = try {
                buildAndInstall(id)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                log.e(e) { "Create APK on the phone failed" }
                PhoneApkRun.Failed(PhoneApkProblem.Crashed)
            }
            set(id, result)
        }
    }

    /** Opens the installed app; false when it was uninstalled meanwhile. */
    fun open(id: ProjectId): Boolean {
        val installed = runs.value[id] as? PhoneApkRun.Installed ?: return false
        val opened = installer.open(installed.packageName)
        if (!opened) set(id, PhoneApkRun.Idle)
        return opened
    }

    private suspend fun buildAndInstall(id: ProjectId): PhoneApkRun {
        val outcome = builder.build(id) { progress -> set(id, PhoneApkRun.Building(progress)) }
        val built = when (outcome) {
            is ApkOutcome.Built -> outcome
            is ApkOutcome.Errors -> {
                log.w { "The app doesn't build: ${outcome.diagnostics.take(LOGGED_DIAGNOSTICS)}" }
                return PhoneApkRun.Failed(PhoneApkProblem.AppDoesNotBuild)
            }
            is ApkOutcome.Failed -> return PhoneApkRun.Failed(
                when (outcome.reason) {
                    ApkFailure.UnsupportedDevice -> PhoneApkProblem.UnsupportedDevice
                    ApkFailure.LibrariesMissing -> PhoneApkProblem.LibrariesMissing
                    ApkFailure.Crashed -> PhoneApkProblem.Crashed
                },
            )
        }
        set(id, PhoneApkRun.Installing)
        return when (val installed = installer.install(built.apk, built.packageName)) {
            is InstallResult.Installed -> PhoneApkRun.Installed(installed.packageName)
            InstallResult.Cancelled -> PhoneApkRun.Failed(PhoneApkProblem.Cancelled)
            InstallResult.Conflict -> PhoneApkRun.Failed(PhoneApkProblem.Conflict)
            InstallResult.NoSpace -> PhoneApkRun.Failed(PhoneApkProblem.NoSpace)
            is InstallResult.Failed -> {
                log.w { "Install failed: ${installed.status} ${installed.message}" }
                PhoneApkRun.Failed(PhoneApkProblem.InstallFailed)
            }
        }
    }

    private fun set(id: ProjectId, run: PhoneApkRun) {
        runs.update { it + (id to run) }
    }

    private companion object {
        const val LOGGED_DIAGNOSTICS = 5
    }
}
