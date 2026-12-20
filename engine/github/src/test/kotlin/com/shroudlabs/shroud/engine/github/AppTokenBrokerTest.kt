package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.TextContent
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.time.Clock
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest

class AppTokenBrokerTest {
    private val repo = RepoRef("Jane", "Recipes")
    private val requests = mutableListOf<HttpRequestData>()
    private var status = HttpStatusCode.OK
    private var body = """{"token":"ghs_1","expires_at":"2027-01-15T10:00:00Z"}"""
    private var offline = false
    private var userToken: String? = "user-token"
    private val clock = MutableClock(Instant.parse("2027-01-15T09:00:00Z"))

    private val broker = AppTokenBroker(
        engine = MockEngine { request ->
            if (offline) throw java.net.UnknownHostException("backend.test")
            requests += request
            respond(body, status, headersOf(HttpHeaders.ContentType, "application/json"))
        },
        userToken = { userToken },
        backendUrl = "https://backend.test",
        clock = clock,
    )

    @Test
    fun `asks the backend with the user's sign-in and the repo`() = runTest {
        val granted = assertIs<RepoTokenResult.Granted>(broker.token(repo))

        assertEquals("ghs_1", granted.token)
        assertEquals(Instant.parse("2027-01-15T10:00:00Z"), granted.expiresAt)
        val request = requests.single()
        assertEquals("https://backend.test/v1/token", request.url.toString())
        assertEquals("Bearer user-token", request.headers[HttpHeaders.Authorization])
        assertEquals("""{"owner":"Jane","repo":"Recipes"}""", (request.body as? TextContent)?.text ?: request.bodyText)
    }

    @Test
    fun `reuses a token until ten minutes before it expires`() = runTest {
        broker.token(repo)
        clock.advance(49.minutes)
        broker.token(RepoRef("jane", "recipes"))
        assertEquals(1, requests.size)

        clock.advance(2.minutes)
        broker.token(repo)
        assertEquals(2, requests.size)
    }

    @Test
    fun `a new sign-in asks again`() = runTest {
        broker.token(repo)
        userToken = "someone-else"
        broker.token(repo)
        assertEquals(2, requests.size)
    }

    @Test
    fun `signed out never calls the backend`() = runTest {
        userToken = null
        assertEquals(RepoTokenResult.SignedOut, broker.token(repo))
        assertEquals(0, requests.size)
    }

    @Test
    fun `maps the backend's refusals`() = runTest {
        val cases = mapOf(
            HttpStatusCode.Unauthorized to RepoTokenResult.SignedOut,
            HttpStatusCode.NotFound to RepoTokenResult.NotInstalled,
            HttpStatusCode.Forbidden to RepoTokenResult.NoWriteAccess,
            HttpStatusCode.BadGateway to RepoTokenResult.Unavailable,
        )
        cases.forEach { (code, expected) ->
            status = code
            body = """{"error":"x"}"""
            broker.forget(repo)
            assertEquals(expected, broker.token(repo), "for $code")
        }
    }

    @Test
    fun `a refusal is remembered for a minute, then asked again`() = runTest {
        status = HttpStatusCode.NotFound
        body = """{"error":"not_installed"}"""
        broker.token(repo)
        broker.token(repo)
        assertEquals(1, requests.size)

        clock.advance(61.minutes / 60)
        status = HttpStatusCode.OK
        body = """{"token":"ghs_2","expires_at":"2027-01-15T10:00:00Z"}"""
        assertIs<RepoTokenResult.Granted>(broker.token(repo))
    }

    @Test
    fun `offline and broken answers are not cached`() = runTest {
        offline = true
        assertEquals(RepoTokenResult.Offline, broker.token(repo))
        offline = false
        body = "not json"
        assertEquals(RepoTokenResult.Unavailable, broker.token(repo))
        body = """{"token":"ghs_3","expires_at":"2027-01-15T10:00:00Z"}"""
        assertIs<RepoTokenResult.Granted>(broker.token(repo))
    }
}

private class MutableClock(var now: Instant) : Clock {
    override fun now(): Instant = now

    fun advance(by: Duration) {
        now += by
    }
}
