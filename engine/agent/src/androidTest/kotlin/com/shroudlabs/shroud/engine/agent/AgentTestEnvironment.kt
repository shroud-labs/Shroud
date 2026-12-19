package com.shroudlabs.shroud.engine.agent

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.platform.app.InstrumentationRegistry
import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.domain.ChangeRequest
import com.shroudlabs.shroud.core.domain.ChangeRequestId
import com.shroudlabs.shroud.core.domain.InputMode
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.runtime.InterpretedPreview
import com.shroudlabs.shroud.engine.workspace.TemplateSpec
import com.shroudlabs.shroud.engine.workspace.Workspace
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers

/** One instance per process: DataStore refuses two stores on the same file. */
internal object AgentTestEnvironment {
    val context = InstrumentationRegistry.getInstrumentation().targetContext
    val storage = ProjectStorage(context, Dispatchers.IO)
    // `-e templateRef refs/heads/<branch>` tries a template branch.
    private val templateRef = InstrumentationRegistry.getArguments().getString("templateRef") ?: TemplateSpec.HelloWorld.ref
    val workspace = Workspace(storage, TemplateSpec.HelloWorld.copy(ref = templateRef), Dispatchers.IO)
    val preview = InterpretedPreview(workspace, Dispatchers.IO)
    val secrets = SecretStore(
        PreferenceDataStoreFactory.create { context.preferencesDataStoreFile("agent-test-secrets") },
        Dispatchers.IO,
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
