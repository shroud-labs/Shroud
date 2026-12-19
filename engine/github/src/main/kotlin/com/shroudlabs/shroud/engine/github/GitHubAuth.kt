package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.data.Secret
import com.shroudlabs.shroud.core.data.SecretStore
import io.ktor.client.call.body
import io.ktor.client.request.accept
import io.ktor.client.request.forms.submitForm
import io.ktor.http.ContentType
import io.ktor.http.parameters
import kotlin.time.Duration
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What the user types at [verificationUri]. [deviceCode] is only for polling; never show it. */
data class DeviceCode(
    val userCode: String,
    val verificationUri: String,
    val expiresIn: Duration,
    val interval: Duration,
    internal val deviceCode: String,
)

data class GitHubUser(
    val login: String,
    val id: Long,
)

sealed interface SignInResult {
    data class SignedIn(val user: GitHubUser) : SignInResult

    data object Denied : SignInResult

    data object Expired : SignInResult

    data class Failed(val error: GitHubError) : SignInResult
}

sealed interface UserState {
    data class SignedIn(val user: GitHubUser) : UserState

    data object SignedOut : UserState

    data class Unknown(val error: GitHubError) : UserState
}

/**
 * Signs the user in with GitHub's OAuth device flow. The token only proves who the user is
 * (no scopes), so it can read public data and nothing else. Repo writes use the bot token.
 */
class GitHubAuth internal constructor(
    private val flow: DeviceFlow,
    private val secrets: SecretStore,
) {
    constructor(api: GitHubApi, clientId: String, secrets: SecretStore) :
        this(DeviceFlow(api, clientId), secrets)

    suspend fun start(): GitHubResult<DeviceCode> = flow.start()

    /** Polls until the user approves or denies [code], or it expires. Offline polls are retried. */
    suspend fun awaitSignIn(code: DeviceCode): SignInResult = when (val outcome = flow.awaitToken(code)) {
        is TokenOutcome.Granted -> when (val user = flow.fetchUser(outcome.token)) {
            is GitHubResult.Failed -> SignInResult.Failed(user.error)
            is GitHubResult.Ok -> {
                secrets.put(Secret.GitHubUserToken, outcome.token)
                SignInResult.SignedIn(user.value)
            }
        }
        TokenOutcome.Denied -> SignInResult.Denied
        TokenOutcome.Expired -> SignInResult.Expired
        is TokenOutcome.Failed -> SignInResult.Failed(outcome.error)
    }

    /** Who is signed in. A revoked token signs the user out. */
    suspend fun currentUser(): UserState {
        val token = secrets.get(Secret.GitHubUserToken) ?: return UserState.SignedOut
        return when (val result = flow.fetchUser(token)) {
            is GitHubResult.Ok -> UserState.SignedIn(result.value)
            is GitHubResult.Failed -> if (result.error == GitHubError.Unauthorized) {
                secrets.remove(Secret.GitHubUserToken)
                UserState.SignedOut
            } else {
                UserState.Unknown(result.error)
            }
        }
    }

    suspend fun signOut() {
        secrets.remove(Secret.GitHubUserToken)
    }
}

internal sealed interface TokenOutcome {
    data class Granted(val token: String) : TokenOutcome

    data object Denied : TokenOutcome

    data object Expired : TokenOutcome

    data class Failed(val error: GitHubError) : TokenOutcome
}

/** The device-flow protocol without storage, so it runs in JVM tests. */
internal class DeviceFlow(
    private val api: GitHubApi,
    private val clientId: String,
) {
    suspend fun start(): GitHubResult<DeviceCode> = api.guarded {
        val response = api.client.submitForm(
            url = "${api.webUrl}/login/device/code",
            formParameters = parameters {
                append("client_id", clientId)
                append("scope", "")
            },
        ) { accept(ContentType.Application.Json) }
        GitHubApi.errorOf(response)?.let { return@guarded GitHubResult.Failed(it) }
        val body = response.body<DeviceCodeResponse>()
        GitHubResult.Ok(
            DeviceCode(
                userCode = body.userCode,
                verificationUri = body.verificationUri,
                expiresIn = body.expiresIn.seconds,
                interval = body.interval.seconds,
                deviceCode = body.deviceCode,
            ),
        )
    }

    suspend fun awaitToken(code: DeviceCode): TokenOutcome {
        var interval = code.interval
        var waited = Duration.ZERO
        while (waited < code.expiresIn) {
            delay(interval)
            waited += interval
            when (val poll = pollOnce(code)) {
                is GitHubResult.Failed -> {
                    if (poll.error != GitHubError.Offline) return TokenOutcome.Failed(poll.error)
                }
                is GitHubResult.Ok -> {
                    val body = poll.value
                    body.accessToken?.let { return TokenOutcome.Granted(it) }
                    when (body.error) {
                        "authorization_pending" -> Unit
                        // GitHub wants the new interval kept for all later polls.
                        "slow_down" -> interval = body.interval?.seconds ?: (interval + 5.seconds)
                        "expired_token" -> return TokenOutcome.Expired
                        "access_denied" -> return TokenOutcome.Denied
                        else -> return TokenOutcome.Failed(GitHubError.Unexpected)
                    }
                }
            }
        }
        return TokenOutcome.Expired
    }

    suspend fun fetchUser(token: String): GitHubResult<GitHubUser> =
        api.callFor<UserResponse>(api.api("user"), token).map { GitHubUser(it.login, it.id) }

    private suspend fun pollOnce(code: DeviceCode): GitHubResult<TokenResponse> = api.guarded {
        val response = api.client.submitForm(
            url = "${api.webUrl}/login/oauth/access_token",
            formParameters = parameters {
                append("client_id", clientId)
                append("device_code", code.deviceCode)
                append("grant_type", DEVICE_GRANT)
            },
        ) { accept(ContentType.Application.Json) }
        GitHubApi.errorOf(response)?.let { return@guarded GitHubResult.Failed(it) }
        GitHubResult.Ok(response.body<TokenResponse>())
    }

    private companion object {
        const val DEVICE_GRANT = "urn:ietf:params:oauth:grant-type:device_code"
    }
}

@Serializable
private data class DeviceCodeResponse(
    @SerialName("device_code") val deviceCode: String,
    @SerialName("user_code") val userCode: String,
    @SerialName("verification_uri") val verificationUri: String,
    @SerialName("expires_in") val expiresIn: Int,
    val interval: Int = 5,
)

@Serializable
private data class TokenResponse(
    @SerialName("access_token") val accessToken: String? = null,
    val error: String? = null,
    val interval: Int? = null,
)

@Serializable
private data class UserResponse(
    val login: String,
    val id: Long,
)
