package com.shroudlabs.shroud

import android.app.Application
import com.shroudlabs.shroud.core.data.dataModule
import com.shroudlabs.shroud.di.flavorModule
import com.shroudlabs.shroud.engine.agent.agentModule
import com.shroudlabs.shroud.engine.git.gitModule
import com.shroudlabs.shroud.engine.github.githubModule
import com.shroudlabs.shroud.engine.runtime.runtimeModule
import com.shroudlabs.shroud.engine.voice.voiceModule
import com.shroudlabs.shroud.engine.workspace.workspaceModule
import com.shroudlabs.shroud.feature.projects.projectsModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class ShroudApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@ShroudApplication)
            modules(dataModule, workspaceModule, gitModule, githubModule, runtimeModule, agentModule, voiceModule, flavorModule, projectsModule)
        }
    }
}
