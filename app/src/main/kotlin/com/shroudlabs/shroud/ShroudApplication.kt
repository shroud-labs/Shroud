package com.shroudlabs.shroud

import android.app.Application
import com.shroudlabs.shroud.core.data.dataModule
import com.shroudlabs.shroud.di.buildTypeModule
import com.shroudlabs.shroud.engine.agent.agentModule
import com.shroudlabs.shroud.engine.apk.apkModule
import com.shroudlabs.shroud.engine.compiler.compilerModule
import com.shroudlabs.shroud.engine.git.gitModule
import com.shroudlabs.shroud.engine.github.githubModule
import com.shroudlabs.shroud.engine.libraries.librariesModule
import com.shroudlabs.shroud.engine.preview.previewModule
import com.shroudlabs.shroud.engine.voice.voiceModule
import com.shroudlabs.shroud.engine.workspace.workspaceModule
import com.shroudlabs.shroud.feature.projects.projectsModule
import com.shroudlabs.shroud.feature.publish.publishModule
import com.shroudlabs.shroud.feature.settings.settingsModule
import com.shroudlabs.shroud.feature.studio.studioModule
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

class ShroudApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        // :compiler and :preview run wrapped-app tooling and code: no Koin, secrets or networking there.
        if (getProcessName() != packageName) return
        startKoin {
            androidContext(this@ShroudApplication)
            // Workers get constructor injection; WorkManager's own initializer is removed in the manifest.
            workManagerFactory()
            modules(
                dataModule,
                workspaceModule,
                gitModule,
                githubModule,
                compilerModule,
                apkModule,
                librariesModule,
                previewModule,
                agentModule,
                voiceModule,
                projectsModule,
                studioModule,
                publishModule,
                settingsModule,
                buildTypeModule,
            )
        }
    }
}
