package com.shroudlabs.shroud.feature.publish

import androidx.work.WorkManager
import com.shroudlabs.shroud.core.domain.ProjectId
import com.shroudlabs.shroud.engine.github.GitHubAuth
import com.shroudlabs.shroud.engine.github.UserState
import kotlin.time.Clock
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.dsl.workerOf
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val publishModule = module {
    // Publishing and CI builds outlive the Publish screen, so they run in a process-wide scope.
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    single { RepoAccess(repos = get(), authorizer = get()) }
    single<PublishQueue> {
        val context = androidContext()
        WorkManagerPublishQueue { WorkManager.getInstance(context) }
    }
    workerOf(::PublishWorker)
    single { RepoConnector(projects = get(), git = get(), repos = get(), access = get()) }
    single { CiFixer(actions = get(), agent = get(), git = get(), clock = Clock.System) }
    single {
        val auth: GitHubAuth = get()
        Publisher(
            projects = get(),
            git = get(),
            workspace = get(),
            access = get(),
            repos = get(),
            pulls = get(),
            actions = get(),
            fixer = get(),
            queue = get(),
            signedInLogin = { (auth.currentUser() as? UserState.SignedIn)?.user?.login },
            clock = Clock.System,
            scope = scope,
        )
    }
    single { CiApkBuilder(projects = get(), access = get(), actions = get(), clock = Clock.System, scope = scope) }
    single { PhoneApkBuilder(builder = get(), installer = get(), scope = scope) }
    viewModel { params ->
        PublishViewModel(
            projectId = params.get<ProjectId>(),
            projects = get(),
            connector = get(),
            publisher = get(),
            apkBuilder = get(),
            phoneApkBuilder = get(),
            access = get(),
            connectivity = get(),
        )
    }
}
