package com.shroudlabs.shroud.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.Project
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.core.domain.ProjectOrigin
import com.shroudlabs.shroud.core.domain.RepoRef
import java.util.UUID
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** The user's projects, newest first. Each project's files live in [storage] under its id. */
class ProjectRepository(
    private val dataStore: DataStore<Preferences>,
    private val storage: ProjectStorage,
) {
    private val log = Logger.withTag("ProjectRepository")
    private val createdAtMillis = System.currentTimeMillis()

    val projects: Flow<List<Project>> = dataStore.data.map { prefs ->
        prefs.asMap().mapNotNull { (key, value) ->
            if (key.name.startsWith(PREFIX)) decode(value as? String) else null
        }.sortedByDescending { it.createdAt }
    }

    fun newId(): ProjectId = ProjectId(UUID.randomUUID().toString().replace("-", ""))

    suspend fun get(id: ProjectId): Project? = projects.first().firstOrNull { it.id == id }

    suspend fun save(project: Project) {
        dataStore.edit { it[key(project.id)] = json.encodeToString(ProjectRecord.serializer(), ProjectRecord.of(project)) }
    }

    /** Removes the project and every file it owns on the device. Its GitHub repo is untouched. */
    suspend fun delete(id: ProjectId) {
        dataStore.edit { it.remove(key(id)) }
        storage.delete(id)
    }

    /**
     * Deletes folders left by a create or import that never finished (e.g. the app was killed).
     * Folders made since this repository was created belong to a create or import still running.
     */
    suspend fun deleteUnsavedFolders() {
        val saved = projects.first().map { it.id }.toSet()
        val stale = storage.projectIds().filter { it !in saved && storage.projectDir(it).lastModified() < createdAtMillis }
        stale.forEach {
            log.i { "Deleting unsaved project folder ${it.value}" }
            storage.delete(it)
        }
    }

    private fun key(id: ProjectId): Preferences.Key<String> = stringPreferencesKey(PREFIX + id.value)

    private fun decode(value: String?): Project? = try {
        value?.let { json.decodeFromString(ProjectRecord.serializer(), it).toProject() }
    } catch (e: SerializationException) {
        log.w(e) { "Skipping unreadable project record" }
        null
    } catch (e: IllegalArgumentException) {
        log.w(e) { "Skipping invalid project record" }
        null
    }

    private companion object {
        const val PREFIX = "project_"
        val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
private data class ProjectRecord(
    val id: String,
    val name: String,
    val owner: String? = null,
    val repo: String? = null,
    val origin: String,
    val defaultBranch: String,
    val createdAtMillis: Long,
    val lastGoodCommit: String? = null,
    /** Written before P5 made creating local-only; "SettingUp" means the GitHub repo was never finished. */
    val status: String? = null,
) {
    fun toProject() = Project(
        id = ProjectId(id),
        name = name,
        repo = if (owner != null && repo != null && status != LEGACY_SETTING_UP) RepoRef(owner, repo) else null,
        origin = ProjectOrigin.valueOf(origin),
        defaultBranch = defaultBranch,
        createdAt = Instant.fromEpochMilliseconds(createdAtMillis),
        lastGoodCommit = lastGoodCommit?.let(::CommitId),
    )

    companion object {
        const val LEGACY_SETTING_UP = "SettingUp"

        fun of(project: Project) = ProjectRecord(
            id = project.id.value,
            name = project.name,
            owner = project.repo?.owner,
            repo = project.repo?.name,
            origin = project.origin.name,
            defaultBranch = project.defaultBranch,
            createdAtMillis = project.createdAt.toEpochMilliseconds(),
            lastGoodCommit = project.lastGoodCommit?.value,
        )
    }
}
