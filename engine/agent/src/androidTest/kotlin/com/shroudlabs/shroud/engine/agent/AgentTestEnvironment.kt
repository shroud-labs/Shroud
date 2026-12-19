package com.shroudlabs.shroud.engine.agent

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.AppSettings
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.data.UsageRepository
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeRequestId
import com.shroudlabs.shroud.core.domain.CodeValidator
import com.shroudlabs.shroud.core.domain.Diagnostic
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.Severity
import com.shroudlabs.shroud.engine.workspace.TemplateSpec
import com.shroudlabs.shroud.engine.workspace.Workspace
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers

/** One instance per process: DataStore refuses two stores on the same file. */
internal object AgentTestEnvironment {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val storage = ProjectStorage(context, Dispatchers.IO)
    val workspace = Workspace(storage, TemplateSpec.HelloWorld, Dispatchers.IO)

    /** Stands in for the compiler (which lives in the app): any Kotlin file calling `Unknown(` is an error. */
    val validator = CodeValidator { projectId ->
        storage.checkoutDir(projectId).walkTopDown()
            .filter { it.isFile && it.extension == "kt" && "Unknown(" in it.readText() }
            .map { Diagnostic(Severity.Error, "Unresolved reference 'Unknown'.", null) }
            .toList()
    }
    val secrets = SecretStore(
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("agent-test-secrets") },
        Dispatchers.IO,
    )

    val settings = AppSettings(PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("agent-test-settings") })
    val usage = UsageRepository(
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("agent-test-usage") },
        Clock.System,
    )

    fun request(projectId: ProjectId, instruction: String) = ChangeRequest(
        id = ChangeRequestId("req-1"),
        projectId = projectId,
        instruction = instruction,
        inputMode = InputMode.Typed,
        selection = null,
        requestedAt = Clock.System.now(),
    )
}
