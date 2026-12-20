package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.BuildStatus
import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.time.Instant
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class PublishApiTest {
    private val repo = RepoRef("koubicl", "Nivali")

    @Test
    fun `find reads push permission`() = runTest {
        val fake = FakeGitHub {
            json("""{"name":"Nivali","owner":{"login":"koubicl"},"default_branch":"develop","private":true,"permissions":{"push":true}}""")
        }
        val info = (GitHubRepos(fake.api).find(repo) as GitHubResult.Ok).value
        assertEquals(true, info.canPush)
        assertEquals("develop", info.defaultBranch)
    }

    @Test
    fun `accepts the matching invitation only`() = runTest {
        val fake = FakeGitHub { request ->
            if (request.method == HttpMethod.Get) {
                json("""[{"id":7,"repository":{"full_name":"someone/else"}},{"id":9,"repository":{"full_name":"KOUBICL/nivali"}}]""")
            } else {
                json("", HttpStatusCode.NoContent)
            }
        }
        assertEquals(GitHubResult.Ok(InvitationResult.Accepted), GitHubRepos(fake.api).acceptInvitation(repo))
        val accept = fake.requests.last()
        assertEquals(HttpMethod.Patch, accept.method)
        assertEquals("/user/repository_invitations/9", accept.url.encodedPath)
    }

    @Test
    fun `no invitation is NoneFound`() = runTest {
        val fake = FakeGitHub { json("[]") }
        assertEquals(GitHubResult.Ok(InvitationResult.NoneFound), GitHubRepos(fake.api).acceptInvitation(repo))
        assertEquals(1, fake.requests.size)
    }

    @Test
    fun `empty repo has no commits`() = runTest {
        val empty = FakeGitHub { json("[]") }
        assertEquals(GitHubResult.Ok(false), GitHubRepos(empty.api).hasCommits(repo))
        val full = FakeGitHub { json("""[{"name":"main"}]""") }
        assertEquals(GitHubResult.Ok(true), GitHubRepos(full.api).hasCommits(repo))
    }

    @Test
    fun `dispatch posts the ref`() = runTest {
        val fake = FakeGitHub { json("", HttpStatusCode.NoContent) }
        assertEquals(GitHubResult.Ok(Unit), GitHubActions(fake.api).dispatch(repo, "develop"))
        val request = fake.requests.single()
        assertEquals("/repos/koubicl/Nivali/actions/workflows/ci.yml/dispatches", request.url.encodedPath)
        assertEquals("develop", Json.parseToJsonElement(request.bodyText).jsonObject["ref"]!!.jsonPrimitive.content)
    }

    @Test
    fun `dispatched run ignores runs started before the dispatch`() = runTest {
        val runs = """{"workflow_runs":[
            {"id":2,"head_sha":"b","status":"queued","html_url":"https://web.test/r/2","created_at":"2026-12-19T10:00:05Z"},
            {"id":1,"head_sha":"a","status":"completed","conclusion":"success","html_url":"https://web.test/r/1","created_at":"2026-12-19T09:00:00Z"}]}"""
        val fake = FakeGitHub { json(runs) }
        val actions = GitHubActions(fake.api)
        val found = (actions.dispatchedRun(repo, "develop", Instant.parse("2026-12-19T10:00:00Z")) as GitHubResult.Ok).value
        assertEquals(2L, found?.id)
        assertEquals(BuildStatus.Queued, found?.status)
        val late = (actions.dispatchedRun(repo, "develop", Instant.parse("2026-12-19T11:00:00Z")) as GitHubResult.Ok).value
        assertNull(late)
        assertEquals("workflow_dispatch", fake.requests.first().url.parameters["event"])
    }

    @Test
    fun `artifact links point at the run on the web`() = runTest {
        val fake = FakeGitHub { json("""{"artifacts":[{"id":44,"name":"android-apk","expired":false}]}""") }
        val artifacts = (GitHubActions(fake.api).artifacts(repo, 12) as GitHubResult.Ok).value
        assertEquals("https://web.test/koubicl/Nivali/actions/runs/12/artifacts/44", artifacts.single().url)
        assertEquals(GitHubActions.APK_ARTIFACT, artifacts.single().name)
    }
}
