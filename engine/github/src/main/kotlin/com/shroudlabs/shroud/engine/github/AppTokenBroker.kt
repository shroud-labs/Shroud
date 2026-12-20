package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.contentType
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlin.time.Clock
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the backend said about publishing to one repo. */
sealed interface RepoTokenResult {
    data class Granted(val token: String, val expiresAt: Instant) : RepoTokenResult

    /** No GitHub sign-in on this phone, or the backend found the sign-in revoked. */
    data object SignedOut : RepoTokenResult

    /** The Shroud GitHub App isn't installed on the repo (or the repo doesn't exist). */
    data object NotInstalled : RepoTokenResult

    /** The App is installed, but the signed-in user can't write to the repo. */
    data object NoWriteAccess : RepoTokenResult

    data object Offline : RepoTokenResult

    /** GitHub or the backend failed; worth retrying later. */
    data object Unavailable : RepoTokenResult
}

/**
 * Gets 1-hour, single-repo GitHub App tokens from Shroud's backend (B2), so no long-lived bot
 * credential is on the phone. The user's GitHub sign-in (identity only) proves who is asking.
 * Tokens are kept in memory until [REFRESH_BEFORE] their expiry; refusals for [REFUSAL_TTL].
 */
class AppTokenBroker(
    engine: HttpClientEngine,
    /** The user's GitHub sign-in token ([GitHubAuth]); null when signed out. */
    private val userToken: suspend () -> String?,
    private val backendUrl: String = BACKEND_URL,
    private val clock: Clock = Clock.System,
) {
    private val client = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 30_000
        }
    }

    private class Cached(val result: RepoTokenResult, val validUntil: Instant)

    private val mutex = Mutex()
    private val cache = mutableMapOf<CacheKey, Cached>()

    private data class CacheKey(val owner: String, val name: String, val userToken: String)

    suspend fun token(repo: RepoRef): RepoTokenResult {
        val user = userToken() ?: return RepoTokenResult.SignedOut
        // GitHub names are case-insensitive.
        val key = CacheKey(repo.owner.lowercase(), repo.name.lowercase(), user)
        return mutex.withLock {
            cache[key]?.takeIf { clock.now() < it.validUntil }?.let { return@withLock it.result }
            val result = request(repo, user)
            cacheUntil(result)?.let { cache[key] = Cached(result, it) } ?: cache.remove(key)
            result
        }
    }

    /** The sign-in changed or the token was refused by GitHub: ask the backend again next time. */
    suspend fun forget(repo: RepoRef) = mutex.withLock {
        cache.keys.removeAll { it.owner == repo.owner.lowercase() && it.name == repo.name.lowercase() }
    }

    private fun cacheUntil(result: RepoTokenResult): Instant? = when (result) {
        is RepoTokenResult.Granted -> result.expiresAt - REFRESH_BEFORE
        RepoTokenResult.NotInstalled, RepoTokenResult.NoWriteAccess -> clock.now() + REFUSAL_TTL
        RepoTokenResult.SignedOut, RepoTokenResult.Offline, RepoTokenResult.Unavailable -> null
    }

    private suspend fun request(repo: RepoRef, userToken: String): RepoTokenResult = try {
        val response = client.post("$backendUrl/v1/token") {
            bearerAuth(userToken)
            contentType(ContentType.Application.Json)
            setBody(BrokerTokenRequest(repo.owner, repo.name))
        }
        when (response.status) {
            HttpStatusCode.OK -> response.body<BrokerTokenResponse>().let {
                RepoTokenResult.Granted(it.token, Instant.parse(it.expiresAt))
            }
            HttpStatusCode.Unauthorized -> RepoTokenResult.SignedOut
            HttpStatusCode.NotFound -> RepoTokenResult.NotInstalled
            HttpStatusCode.Forbidden -> RepoTokenResult.NoWriteAccess
            else -> RepoTokenResult.Unavailable
        }
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        RepoTokenResult.Offline
    } catch (_: SerializationException) {
        RepoTokenResult.Unavailable
    } catch (_: ContentConvertException) {
        RepoTokenResult.Unavailable
    } catch (_: IllegalArgumentException) {
        RepoTokenResult.Unavailable
    }

    companion object {
        /** Cloudflare Worker in `backend/` (decisions 2026-12-20 B2). */
        const val BACKEND_URL = "https://shroud-backend.shroud-backend.workers.dev"

        /** The GitHub App users install on their repo. */
        const val INSTALL_URL = "https://github.com/apps/shroud-app/installations/new"

        val REFRESH_BEFORE = 10.minutes
        val REFUSAL_TTL = 1.minutes
    }
}

@Serializable
private data class BrokerTokenRequest(
    val owner: String,
    val repo: String,
)

@Serializable
private data class BrokerTokenResponse(
    val token: String,
    @SerialName("expires_at") val expiresAt: String,
)

/** Says whether Shroud may publish to a repo, and why not. */
fun interface RepoAuthorizer {
    suspend fun authorize(repo: RepoRef): RepoTokenResult

    /** Whether publishing can work at all on this phone (signed in, or a dev token). */
    suspend fun isAvailable(): Boolean = true
}

/**
 * The credentials for repo writes: a dev token from developer settings (debug builds only, P4)
 * wins; otherwise a 1-hour App token from the backend (B2). Pushes and REST calls use [token].
 */
class RepoCredentials(
    private val secrets: SecretStore,
    private val broker: AppTokenBroker,
) : RepoAuthorizer, GitHubTokenSource {
    override suspend fun isAvailable(): Boolean =
        secrets.get(Secret.GitHubToken) != null || secrets.get(Secret.GitHubUserToken) != null

    override suspend fun authorize(repo: RepoRef): RepoTokenResult =
        secrets.get(Secret.GitHubToken)?.let { RepoTokenResult.Granted(it, Instant.DISTANT_FUTURE) }
            ?: broker.token(repo)

    override suspend fun token(repo: RepoRef): String? = (authorize(repo) as? RepoTokenResult.Granted)?.token
}
