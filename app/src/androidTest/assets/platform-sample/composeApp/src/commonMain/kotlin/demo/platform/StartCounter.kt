package demo.platform

import androidx.compose.runtime.Composable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import okio.Path.Companion.toPath

@Composable
expect fun rememberDataStorePath(name: String): String

fun createDataStore(path: String): DataStore<Preferences> =
    PreferenceDataStoreFactory.createWithPath(produceFile = { path.toPath() })

class StartCounter(private val store: DataStore<Preferences>) {
    val starts: Flow<Int> = store.data.map { it[STARTS] ?: 0 }

    suspend fun recordStart() {
        store.edit { it[STARTS] = (it[STARTS] ?: 0) + 1 }
    }

    private companion object {
        val STARTS = intPreferencesKey("starts")
    }
}
