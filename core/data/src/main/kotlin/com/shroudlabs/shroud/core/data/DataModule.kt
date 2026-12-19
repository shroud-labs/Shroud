package com.shroudlabs.shroud.core.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import kotlinx.coroutines.Dispatchers
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val dataModule = module {
    single {
        SecretStore(
            dataStore = PreferenceDataStoreFactory.create {
                androidContext().preferencesDataStoreFile("secrets")
            },
            ioDispatcher = Dispatchers.IO,
        )
    }
    single { ConnectivityMonitor(androidContext()) }
    single { ProjectStorage(androidContext(), Dispatchers.IO) }
    single {
        ProjectRepository(
            dataStore = PreferenceDataStoreFactory.create {
                androidContext().preferencesDataStoreFile("projects")
            },
            storage = get(),
        )
    }
}
