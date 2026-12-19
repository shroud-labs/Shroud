package com.shroudlabs.shroud.engine.github

import io.ktor.client.engine.okhttp.OkHttp
import org.koin.dsl.module

/**
 * Client ID of the `shroud-labs` OAuth App (device flow enabled). Public by design: device flow
 * uses no client secret, so the ID alone grants nothing.
 */
internal const val OAUTH_CLIENT_ID = "Ov23liqMYbLr7wxUJz79"

// GitHubTokenSource (bot token for repo writes) is bound in gitModule; both engines share it.
val githubModule = module {
    single { GitHubApi(engine = OkHttp.create(), tokens = get()) }
    single { GitHubAuth(api = get(), clientId = OAUTH_CLIENT_ID, secrets = get()) }
    single { GitHubRepos(get()) }
    single { GitHubPullRequests(get()) }
    single { GitHubActions(get()) }
}
