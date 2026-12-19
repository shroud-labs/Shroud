package com.shroudlabs.shroud.engine.github

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest

class DeviceFlowTest {
    private val code = DeviceCode(
        userCode = "ABCD-1234",
        verificationUri = "https://web.test/login/device",
        expiresIn = 60.seconds,
        interval = 5.seconds,
        deviceCode = "device-secret",
    )

    private fun flowAnswering(vararg tokenBodies: String): Pair<FakeGitHub, DeviceFlow> {
        val queue = ArrayDeque(tokenBodies.toList())
        val fake = FakeGitHub { request ->
            when (request.url.encodedPath) {
                "/login/oauth/access_token" -> json(queue.removeFirst())
                "/user" -> json("""{"login":"octo","id":42}""")
                else -> error("unexpected ${request.url}")
            }
        }
        return fake to DeviceFlow(fake.api, "client-1")
    }

    @Test
    fun `start parses the device code and asks for no scopes`() = runTest {
        val fake = FakeGitHub {
            json(
                """{"device_code":"dc","user_code":"WXYZ-0001","verification_uri":"https://github.com/login/device",
                "expires_in":899,"interval":5}""",
            )
        }
        val result = DeviceFlow(fake.api, "client-1").start()
        val started = (result as GitHubResult.Ok).value
        assertEquals("WXYZ-0001", started.userCode)
        assertEquals(899.seconds, started.expiresIn)
        val request = fake.requests.single()
        assertEquals("https://web.test/login/device/code", request.url.toString())
        assertTrue("client_id=client-1" in request.bodyText)
        assertTrue("scope=" in request.bodyText)
        assertEquals(null, request.headers["Authorization"])
    }

    @Test
    fun `pending then slow_down then granted keeps the slower interval`() = runTest {
        val (fake, flow) = flowAnswering(
            """{"error":"authorization_pending"}""",
            """{"error":"slow_down","interval":10}""",
            """{"error":"authorization_pending"}""",
            """{"access_token":"user-token","token_type":"bearer","scope":""}""",
        )
        val outcome = flow.awaitToken(code)
        assertEquals(TokenOutcome.Granted("user-token"), outcome)
        assertEquals((5 + 5 + 10 + 10) * 1000L, currentTime)
        assertTrue(fake.requests.all { "grant_type=urn%3Aietf" in it.bodyText })
    }

    @Test
    fun `denied and expired end the poll`() = runTest {
        assertEquals(TokenOutcome.Denied, flowAnswering("""{"error":"access_denied"}""").second.awaitToken(code))
        assertEquals(TokenOutcome.Expired, flowAnswering("""{"error":"expired_token"}""").second.awaitToken(code))
    }

    @Test
    fun `stops locally when the code expires`() = runTest {
        val pending = Array(20) { """{"error":"authorization_pending"}""" }
        val outcome = flowAnswering(*pending).second.awaitToken(code)
        assertEquals(TokenOutcome.Expired, outcome)
        assertEquals(60_000L, currentTime)
    }

    @Test
    fun `fetchUser reads login with the user token`() = runTest {
        val (fake, flow) = flowAnswering()
        val user = flow.fetchUser("user-token")
        assertEquals(GitHubResult.Ok(GitHubUser("octo", 42)), user)
        assertEquals("Bearer user-token", fake.requests.single().headers["Authorization"])
    }
}
