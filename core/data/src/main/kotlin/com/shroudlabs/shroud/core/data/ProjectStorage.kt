package com.shroudlabs.shroud.core.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.shroudlabs.shroud.core.domain.ProjectId
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.withContext

/**
 * One directory per wrapped project under `files/projects/<id>/`, so projects never share
 * files or preferences and deleting a project removes everything it owns.
 */
class ProjectStorage(
    context: Context,
    private val ioDispatcher: CoroutineDispatcher,
) {
    private val root = File(context.filesDir, "projects")
    private val preferenceStores = ConcurrentHashMap<ProjectId, ProjectPreferences>()

    fun projectDir(id: ProjectId): File = File(root, id.requireSafe().value)

    fun checkoutDir(id: ProjectId): File = File(projectDir(id), "checkout")

    fun workDir(id: ProjectId): File = File(projectDir(id), "work")

    suspend fun projectIds(): List<ProjectId> = withContext(ioDispatcher) {
        root.listFiles()?.filter { it.isDirectory && SAFE_ID.matches(it.name) }?.map { ProjectId(it.name) }.orEmpty()
    }

    fun preferences(id: ProjectId): DataStore<Preferences> =
        preferenceStores.computeIfAbsent(id) {
            val job = SupervisorJob()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(ioDispatcher + job)) {
                File(projectDir(it), "settings.preferences_pb")
            }
            ProjectPreferences(store, job)
        }.store

    suspend fun delete(id: ProjectId) {
        preferenceStores.remove(id)?.job?.cancelAndJoin()
        withContext(ioDispatcher) { projectDir(id).deleteRecursively() }
    }

    private class ProjectPreferences(
        val store: DataStore<Preferences>,
        val job: Job,
    )

    private fun ProjectId.requireSafe(): ProjectId = apply {
        require(SAFE_ID.matches(value)) { "Project id is not a safe path segment" }
    }

    private companion object {
        val SAFE_ID = Regex("[A-Za-z0-9_-]{1,64}")
    }
}
