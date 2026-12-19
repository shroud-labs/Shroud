package com.shroudlabs.shroud.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.shroudlabs.shroud.core.domain.AgentModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** App-wide choices from Settings. Secrets live in [SecretStore], not here. */
class AppSettings(
    private val dataStore: DataStore<Preferences>,
) {
    val model: Flow<AgentModel> = dataStore.data
        .map { prefs -> prefs[MODEL]?.let { name -> AgentModel.entries.firstOrNull { it.name == name } } ?: AgentModel.Default }
        .distinctUntilChanged()

    /** Stored in every build, but only debug builds read it (raw diffs, token counts). */
    val devMode: Flow<Boolean> = dataStore.data.map { it[DEV_MODE] ?: false }.distinctUntilChanged()

    suspend fun currentModel(): AgentModel = model.first()

    suspend fun setModel(model: AgentModel) {
        dataStore.edit { it[MODEL] = model.name }
    }

    suspend fun setDevMode(enabled: Boolean) {
        dataStore.edit { it[DEV_MODE] = enabled }
    }

    private companion object {
        val MODEL = stringPreferencesKey("agent_model")
        val DEV_MODE = booleanPreferencesKey("dev_mode")
    }
}
