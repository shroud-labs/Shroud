package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.Dispatchers
import org.koin.dsl.binds
import org.koin.dsl.module

/**
 * Client ID of the `shroud-labs` OAuth App (device flow enabled). Public by design: device flow
 * uses no client secret, so the ID alone grants nothing.
 */
internal const val OAUTH_CLIENT_ID = "Ov23liqMYbLr7wxUJz79"

val githubModule = module {
    single {
        val secrets = get<SecretStore>()
        AppTokenBroker(engine = OkHttp.create(), userToken = { secrets.get(Secret.GitHubUserToken) })
    }
    // Repo writes: REST here, pushes in engine:git.
    single { RepoCredentials(secrets = get(), broker = get()) } binds arrayOf(GitHubTokenSource::class, RepoAuthorizer::class)
    single { GitHubApi(engine = OkHttp.create(), tokens = get()) }
    single { GitHubAuth(api = get(), clientId = OAUTH_CLIENT_ID, secrets = get()) }
    single { GitHubRepos(get()) }
    single { GitHubPullRequests(get()) }
    single { GitHubActions(get()) }
    single { ShroudReleases(api = get(), downloadEngine = OkHttp.create(), ioDispatcher = Dispatchers.IO) }
}
