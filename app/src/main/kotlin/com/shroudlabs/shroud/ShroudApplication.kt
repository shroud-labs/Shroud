package com.shroudlabs.shroud

import android.app.ActivityManager
import android.app.Application
import android.os.Build
import android.os.Process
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
        // :compiler and :preview run wrapped-app tooling and code: no Koin, secrets or networking there.
        if (!isMainProcess()) return
        startKoin {
            androidContext(this@ShroudApplication)
            modules(dataModule, workspaceModule, gitModule, githubModule, runtimeModule, agentModule, voiceModule, flavorModule, projectsModule)
        }
    }

    private fun isMainProcess(): Boolean {
        val name = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            getSystemService(ActivityManager::class.java).runningAppProcesses
                ?.firstOrNull { it.pid == Process.myPid() }?.processName
        }
        return name == null || name == packageName
    }
}
