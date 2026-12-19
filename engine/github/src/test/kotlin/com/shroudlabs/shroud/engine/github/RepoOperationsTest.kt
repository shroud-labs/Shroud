package com.shroudlabs.shroud.engine.github

import com.shroudlabs.shroud.core.domain.BuildStatus
import com.shroudlabs.shroud.core.domain.CommitId
import com.shroudlabs.shroud.core.domain.RepoRef
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpMethod
import io.ktor.http.HttpStatusCode
import io.ktor.client.engine.mock.respond
import io.ktor.http.headersOf
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

class RepoOperationsTest {
    private val repo = RepoRef("acme", "app")
    private val sha = CommitId("abc123")

    private fun pullJson(state: String = "open", mergedAt: String? = null) = """
        {"number":5,"html_url":"https://github.com/acme/app/pull/5","title":"Add button","state":"$state",
         "merged_at":${mergedAt?.let { "\"$it\"" } ?: "null"},
         "head":{"ref":"shroud/20261219-add-button","sha":"abc123"},"base":{"ref":"main","sha":"def456"}}
    """.trimIndent()

    @Test
    fun `create repo is public, empty and squash only`() = runTest {
        val fake = FakeGitHub { json("{}", HttpStatusCode.Created) }
        assertEquals(CreateRepoResult.Created, GitHubRepos(fake.api).createInOrg(repo, "My app"))
        val request = fake.requests.single()
        assertEquals(HttpMethod.Post, request.method)
        assertEquals("/orgs/acme/repos", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.bodyText).jsonObject
        assertEquals("app", body["name"]!!.jsonPrimitive.content)
        assertEquals("public", body["visibility"]!!.jsonPrimitive.content)
        assertEquals("false", body["auto_init"]!!.jsonPrimitive.content)
        assertEquals("false", body["allow_merge_commit"]!!.jsonPrimitive.content)
        assertEquals("true", body["allow_squash_merge"]!!.jsonPrimitive.content)
    }

    @Test
    fun `taken name is AlreadyExists only when the repo is there`() = runTest {
        val existing = FakeGitHub { request ->
            if (request.method == HttpMethod.Post) json("{}", HttpStatusCode.UnprocessableEntity) else json("{}")
        }
        assertEquals(CreateRepoResult.AlreadyExists, GitHubRepos(existing.api).createInOrg(repo, ""))
        val invalid = FakeGitHub { request ->
            if (request.method == HttpMethod.Post) json("{}", HttpStatusCode.UnprocessableEntity) else json("{}", HttpStatusCode.NotFound)
        }
        assertEquals(CreateRepoResult.Failed(GitHubError.Invalid), GitHubRepos(invalid.api).createInOrg(repo, ""))
    }

    @Test
    fun `find reads default branch and GitHub's spelling`() = runTest {
        val fake = FakeGitHub {
            json("""{"name":"App","owner":{"login":"Acme"},"default_branch":"develop","private":false}""")
        }
        val found = GitHubRepos(fake.api).find(repo)
        assertEquals(GitHubResult.Ok(RepoInfo(RepoRef("Acme", "App"), "develop", isPrivate = false)), found)
        assertEquals("/repos/acme/app", fake.requests.single().url.encodedPath)
        val missing = FakeGitHub { json("{}", HttpStatusCode.NotFound) }
        assertEquals(GitHubResult.Failed(GitHubError.NotFound), GitHubRepos(missing.api).find(repo))
    }

    @Test
    fun `collaborator gets write access`() = runTest {
        val fake = FakeGitHub { json("{}", HttpStatusCode.Created) }
        assertEquals(GitHubResult.Ok(Unit), GitHubRepos(fake.api).addCollaborator(repo, "jane"))
        val request = fake.requests.single()
        assertEquals(HttpMethod.Put, request.method)
        assertEquals("/repos/acme/app/collaborators/jane", request.url.encodedPath)
        assertEquals("push", Json.parseToJsonElement(request.bodyText).jsonObject["permission"]!!.jsonPrimitive.content)
    }

    @Test
    fun `protection matches protect-main script`() = runTest {
        val fake = FakeGitHub { json("{}") }
        assertEquals(GitHubResult.Ok(Unit), GitHubRepos(fake.api).protectBranch(repo, "main"))
        val request = fake.requests.single()
        assertEquals(HttpMethod.Put, request.method)
        assertEquals("/repos/acme/app/branches/main/protection", request.url.encodedPath)
        val body = Json.parseToJsonElement(request.bodyText).jsonObject
        val checks = body["required_status_checks"]!!.jsonObject
        assertEquals("CI passed", checks["contexts"]!!.jsonArray.single().jsonPrimitive.content)
        assertEquals("true", checks["strict"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, body["restrictions"])
        assertEquals("true", body["enforce_admins"]!!.jsonPrimitive.content)
        assertEquals("true", body["required_linear_history"]!!.jsonPrimitive.content)
        assertEquals("false", body["allow_force_pushes"]!!.jsonPrimitive.content)
        assertEquals("0", body["required_pull_request_reviews"]!!.jsonObject["required_approving_review_count"]!!.jsonPrimitive.content)
    }

    @Test
    fun `create and find pull requests`() = runTest {
        val fake = FakeGitHub { request ->
            if (request.method == HttpMethod.Post) json(pullJson(), HttpStatusCode.Created) else json("[${pullJson()}]")
        }
        val prs = GitHubPullRequests(fake.api)
        val created = (prs.create(repo, "shroud/20261219-add-button", "main", "Add button", "body") as GitHubResult.Ok).value
        assertEquals(5, created.number)
        assertTrue(created.isOpen && !created.merged)
        assertEquals(sha, created.headSha)
        val found = (prs.findOpen(repo, "shroud/20261219-add-button") as GitHubResult.Ok).value
        assertEquals(5, found?.number)
        assertEquals("acme:shroud/20261219-add-button", fake.requests.last().url.parameters["head"])
    }

    @Test
    fun `merged_at marks a listed PR as merged`() = runTest {
        val fake = FakeGitHub { json(pullJson(state = "closed", mergedAt = "2026-12-19T10:00:00Z")) }
        val pr = (GitHubPullRequests(fake.api).get(repo, 5) as GitHubResult.Ok).value
        assertTrue(pr.merged && !pr.isOpen)
    }

    @Test
    fun `merge outcomes`() = runTest {
        suspend fun mergeWith(status: HttpStatusCode, body: String = "{}"): MergeResult {
            val fake = FakeGitHub { json(body, status) }
            return GitHubPullRequests(fake.api).merge(repo, 5, sha).also {
                val sent = Json.parseToJsonElement(fake.requests.single().bodyText).jsonObject
                assertEquals("squash", sent["merge_method"]!!.jsonPrimitive.content)
                assertEquals("abc123", sent["sha"]!!.jsonPrimitive.content)
            }
        }
        assertEquals(MergeResult.Merged(CommitId("m1")), mergeWith(HttpStatusCode.OK, """{"sha":"m1","merged":true}"""))
        assertEquals(MergeResult.NotMergeable, mergeWith(HttpStatusCode.MethodNotAllowed))
        assertEquals(MergeResult.HeadChanged, mergeWith(HttpStatusCode.Conflict))
        assertEquals(MergeResult.Failed(GitHubError.Forbidden), mergeWith(HttpStatusCode.Forbidden))
    }

    @Test
    fun `run status mapping`() {
        assertEquals(BuildStatus.Queued, GitHubActions.statusOf("queued", null))
        assertEquals(BuildStatus.Queued, GitHubActions.statusOf("waiting", null))
        assertEquals(BuildStatus.Running, GitHubActions.statusOf("in_progress", null))
        assertEquals(BuildStatus.Succeeded, GitHubActions.statusOf("completed", "success"))
        assertEquals(BuildStatus.Failed, GitHubActions.statusOf("completed", "failure"))
        assertEquals(BuildStatus.Failed, GitHubActions.statusOf("completed", "timed_out"))
        assertEquals(BuildStatus.Cancelled, GitHubActions.statusOf("completed", "cancelled"))
    }

    @Test
    fun `watch polls until the run finishes`() = runTest {
        val answers = ArrayDeque(
            listOf(
                """{"workflow_runs":[]}""",
                """{"workflow_runs":[{"id":9,"head_sha":"abc123","status":"in_progress","html_url":"u","run_started_at":"2026-12-19T10:00:00Z"}]}""",
                """{"workflow_runs":[{"id":9,"head_sha":"abc123","status":"completed","conclusion":"success","html_url":"u"}]}""",
            ),
        )
        val fake = FakeGitHub { json(answers.removeFirst()) }
        val emitted = GitHubActions(fake.api).watch(repo, sha).toList()
        val statuses = emitted.map { (it as GitHubResult.Ok).value?.status }
        assertEquals(listOf(null, BuildStatus.Running, BuildStatus.Succeeded), statuses)
        val url = fake.requests.first().url
        assertEquals("/repos/acme/app/actions/workflows/ci.yml/runs", url.encodedPath)
        assertEquals("abc123", url.parameters["head_sha"])
    }

    @Test
    fun `watch stops on a non-retryable failure`() = runTest {
        val fake = FakeGitHub { json("{}", HttpStatusCode.NotFound) }
        val emitted = GitHubActions(fake.api).watch(repo, sha).toList()
        assertEquals(listOf<GitHubResult<*>>(GitHubResult.Failed(GitHubError.NotFound)), emitted)
    }

    @Test
    fun `jobs list failed steps`() = runTest {
        val fake = FakeGitHub {
            json(
                """{"jobs":[{"id":1,"name":"Android","status":"completed","conclusion":"failure",
                "steps":[{"name":"Checkout","conclusion":"success"},{"name":"Build","conclusion":"failure"}]}]}""",
            )
        }
        val job = (GitHubActions(fake.api).jobs(repo, 9) as GitHubResult.Ok).value.single()
        assertEquals(BuildJob(1, "Android", BuildStatus.Failed, listOf("Build")), job)
    }

    @Test
    fun `job log follows the redirect without the token`() = runTest {
        val fake = FakeGitHub { request ->
            if (request.url.host == "api.test") {
                respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "https://logs.test/signed?x=1"))
            } else {
                respond("line1\nline2\nerror: boom")
            }
        }
        val log = GitHubActions(fake.api).jobLog(repo, 1, maxChars = 11)
        assertEquals(GitHubResult.Ok("error: boom"), log)
        val (apiCall, logCall) = fake.requests
        assertEquals("Bearer $BOT_TOKEN", apiCall.headers["Authorization"])
        assertEquals("logs.test", logCall.url.host)
        assertEquals(null, logCall.headers["Authorization"])
    }

    @Test
    fun `job log refuses a plain http redirect`() = runTest {
        val fake = FakeGitHub {
            respond("", HttpStatusCode.Found, headersOf(HttpHeaders.Location, "http://logs.test/signed"))
        }
        assertEquals(GitHubResult.Failed(GitHubError.Unexpected), GitHubActions(fake.api).jobLog(repo, 1))
        assertEquals(1, fake.requests.size)
    }
}
