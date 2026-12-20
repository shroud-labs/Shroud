package com.shroudlabs.shroud.engine.git

import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.domain.GitRepository
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import org.koin.dsl.module

// GitHubTokenSource is bound in githubModule (dev token or backend App token).
val gitModule = module {
    single<GitRepository> {
        val storage = get<ProjectStorage>()
        JGitRepository(
            checkouts = storage::checkoutDir,
            tokens = get(),
            identity = CommitIdentity.ShroudApp,
            clock = Clock.System,
            ioDispatcher = Dispatchers.IO,
        )
    }
}
