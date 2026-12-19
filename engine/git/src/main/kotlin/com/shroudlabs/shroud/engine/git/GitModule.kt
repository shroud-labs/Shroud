package com.shroudlabs.shroud.engine.git

import com.shroudlabs.shroud.core.data.ProjectStorage
import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.GitRepository
import kotlin.time.Clock
import kotlinx.coroutines.Dispatchers
import org.koin.dsl.module

val gitModule = module {
    // Debug PAT entered in dev settings (P4) until the backend mints App tokens (B2).
    single<GitHubTokenSource> {
        val secrets = get<SecretStore>()
        GitHubTokenSource { secrets.get(Secret.GitHubToken) }
    }
    single<GitRepository> {
        val storage = get<ProjectStorage>()
        JGitRepository(
            checkouts = storage::checkoutDir,
            tokens = get(),
            identity = CommitIdentity.ShroudBot,
            clock = Clock.System,
            ioDispatcher = Dispatchers.IO,
        )
    }
}
