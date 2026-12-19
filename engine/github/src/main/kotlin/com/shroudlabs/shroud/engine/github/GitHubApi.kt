package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.GitHubTokenSource
import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.HttpRequestBuilder
import io.ktor.client.request.accept
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.header
import io.ktor.client.request.request
import io.ktor.client.statement.HttpResponse
import io.ktor.http.ContentType
import io.ktor.http.HttpStatusCode
import io.ktor.http.URLBuilder
import io.ktor.http.appendPathSegments
import io.ktor.http.isSuccess
import io.ktor.serialization.ContentConvertException
import io.ktor.serialization.kotlinx.json.json
import java.io.IOException
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

sealed interface GitHubResult<out T> {
    data class Ok<T>(val value: T) : GitHubResult<T>

    data class Failed(val error: GitHubError) : GitHubResult<Nothing>
}

enum class GitHubError {
    Offline,

    /** Missing, expired or revoked token. */
    Unauthorized,

    /** The token is valid but lacks a permission, or branch protection refused the action. */
    Forbidden,

    /** Also what GitHub answers for a private repo the token can't see. */
    NotFound,
    RateLimited,
    Conflict,

    /** 405: not possible in the current state, e.g. merging a PR whose checks are red. */
    Refused,

    /** 422: GitHub rejected the payload, e.g. a name that already exists. */
    Invalid,
    ServerError,

    /** A response Shroud couldn't parse. */
    Unexpected,
}

inline fun <T, R> GitHubResult<T>.map(transform: (T) -> R): GitHubResult<R> = when (this) {
    is GitHubResult.Ok -> GitHubResult.Ok(transform(value))
    is GitHubResult.Failed -> this
}

/**
 * HTTP access to GitHub. The REST API is at [apiUrl], OAuth endpoints at [webUrl]. Repo calls
 * use the token from [tokens]; the token goes only into the Authorization header of requests
 * to those two hosts.
 */
class GitHubApi(
    engine: HttpClientEngine,
    private val tokens: GitHubTokenSource,
    val apiUrl: String = "https://api.github.com",
    val webUrl: String = "https://github.com",
) {
    internal val json = Json {
        ignoreUnknownKeys = true
        // Request DTOs carry GitHub's settings as defaults, and `restrictions: null` must be sent.
        encodeDefaults = true
    }

    // Redirects are handled by hand so the token never follows a 302 to another host (job logs).
    internal val client = HttpClient(engine) {
        expectSuccess = false
        followRedirects = false
        install(ContentNegotiation) { json(json) }
        install(HttpTimeout) {
            connectTimeoutMillis = 15_000
            requestTimeoutMillis = 60_000
        }
    }

    internal suspend fun repoToken(repo: RepoRef): String? = tokens.token(repo)

    internal fun api(vararg segments: String, query: Map<String, String> = emptyMap()): String =
        URLBuilder(apiUrl).apply {
            appendPathSegments(*segments)
            query.forEach { (key, value) -> parameters.append(key, value) }
        }.buildString()

    /** Sends a REST request; null [token] sends it anonymously. */
    internal suspend fun call(
        url: String,
        token: String?,
        block: HttpRequestBuilder.() -> Unit = {},
    ): GitHubResult<HttpResponse> = guarded {
        val response = client.request(url) {
            accept(ContentType("application", "vnd.github+json"))
            header("X-GitHub-Api-Version", API_VERSION)
            token?.let { bearerAuth(it) }
            block()
        }
        val error = errorOf(response)
        if (error == null) GitHubResult.Ok(response) else GitHubResult.Failed(error)
    }

    internal suspend inline fun <reified T> callFor(
        url: String,
        token: String?,
        noinline block: HttpRequestBuilder.() -> Unit = {},
    ): GitHubResult<T> = when (val result = call(url, token, block)) {
        is GitHubResult.Failed -> result
        is GitHubResult.Ok -> guarded { GitHubResult.Ok(result.value.body<T>()) }
    }

    internal suspend fun <T> guarded(block: suspend () -> GitHubResult<T>): GitHubResult<T> = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: IOException) {
        // Includes Ktor's request/connect/socket timeouts.
        GitHubResult.Failed(GitHubError.Offline)
    } catch (_: SerializationException) {
        GitHubResult.Failed(GitHubError.Unexpected)
    } catch (_: ContentConvertException) {
        GitHubResult.Failed(GitHubError.Unexpected)
    } catch (_: IllegalArgumentException) {
        GitHubResult.Failed(GitHubError.Unexpected)
    }

    internal companion object {
        const val API_VERSION = "2022-11-28"

        fun errorOf(response: HttpResponse): GitHubError? {
            val status = response.status
            if (status.isSuccess() || status.value in 300..399) return null
            val rateLimited = response.headers["x-ratelimit-remaining"] == "0" ||
                response.headers["retry-after"] != null
            return when {
                status == HttpStatusCode.Unauthorized -> GitHubError.Unauthorized
                status == HttpStatusCode.TooManyRequests -> GitHubError.RateLimited
                status == HttpStatusCode.Forbidden && rateLimited -> GitHubError.RateLimited
                status == HttpStatusCode.Forbidden -> GitHubError.Forbidden
                status == HttpStatusCode.NotFound -> GitHubError.NotFound
                status == HttpStatusCode.Conflict -> GitHubError.Conflict
                status == HttpStatusCode.MethodNotAllowed -> GitHubError.Refused
                status == HttpStatusCode.UnprocessableEntity -> GitHubError.Invalid
                status.value >= 500 -> GitHubError.ServerError
                else -> GitHubError.Unexpected
            }
        }
    }
}
