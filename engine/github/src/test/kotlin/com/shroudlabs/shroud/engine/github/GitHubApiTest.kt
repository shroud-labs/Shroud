package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.http.HttpStatusCode
import java.net.UnknownHostException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlinx.coroutines.test.runTest

class GitHubApiTest {
    private val repo = RepoRef("acme", "app")

    private fun errorFor(status: HttpStatusCode, headers: Map<String, String> = emptyMap()): GitHubError? {
        val fake = FakeGitHub { json("{}", status, headers) }
        return when (val result = kotlinx.coroutines.runBlocking { fake.api.call(fake.api.api("x"), null) }) {
            is GitHubResult.Ok -> null
            is GitHubResult.Failed -> result.error
        }
    }

    @Test
    fun `statuses map to typed errors`() {
        assertEquals(null, errorFor(HttpStatusCode.OK))
        assertEquals(null, errorFor(HttpStatusCode.Found))
        assertEquals(GitHubError.Unauthorized, errorFor(HttpStatusCode.Unauthorized))
        assertEquals(GitHubError.Forbidden, errorFor(HttpStatusCode.Forbidden))
        assertEquals(GitHubError.RateLimited, errorFor(HttpStatusCode.Forbidden, mapOf("x-ratelimit-remaining" to "0")))
        assertEquals(GitHubError.RateLimited, errorFor(HttpStatusCode.TooManyRequests))
        assertEquals(GitHubError.NotFound, errorFor(HttpStatusCode.NotFound))
        assertEquals(GitHubError.Refused, errorFor(HttpStatusCode.MethodNotAllowed))
        assertEquals(GitHubError.Conflict, errorFor(HttpStatusCode.Conflict))
        assertEquals(GitHubError.Invalid, errorFor(HttpStatusCode.UnprocessableEntity))
        assertEquals(GitHubError.ServerError, errorFor(HttpStatusCode.BadGateway))
    }

    @Test
    fun `network failure is offline`() = runTest {
        val fake = FakeGitHub { throw UnknownHostException("api.test") }
        val result = GitHubPullRequests(fake.api).get(repo, 1)
        assertEquals(GitHubResult.Failed(GitHubError.Offline), result)
    }

    @Test
    fun `malformed body is unexpected`() = runTest {
        val fake = FakeGitHub { json("""{"number":"not a number"}""") }
        val result = GitHubPullRequests(fake.api).get(repo, 1)
        assertEquals(GitHubResult.Failed(GitHubError.Unexpected), result)
    }

    @Test
    fun `repo calls send the bot token and api version`() = runTest {
        val fake = FakeGitHub { json("{}", HttpStatusCode.NotFound) }
        GitHubPullRequests(fake.api).get(repo, 7)
        val request = fake.requests.single()
        assertEquals("https://api.test/repos/acme/app/pulls/7", request.url.toString())
        assertEquals("Bearer $BOT_TOKEN", request.headers["Authorization"])
        assertEquals(GitHubApi.API_VERSION, request.headers["X-GitHub-Api-Version"])
    }
}
