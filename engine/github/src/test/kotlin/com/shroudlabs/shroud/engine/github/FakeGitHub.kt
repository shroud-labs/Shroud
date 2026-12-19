package com.shroudlabs.shroud.engine.github

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockRequestHandleScope
import io.ktor.client.engine.mock.respond
import io.ktor.client.request.HttpRequestData
import io.ktor.client.request.HttpResponseData
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.content.OutgoingContent
import io.ktor.http.headersOf

const val BOT_TOKEN = "test-bot-token"

/** Records requests and answers them with [handler]. */
class FakeGitHub(
    private val handler: suspend MockRequestHandleScope.(HttpRequestData) -> HttpResponseData,
) {
    val requests = mutableListOf<HttpRequestData>()

    val api = GitHubApi(
        engine = MockEngine { request ->
            requests += request
            handler(request)
        },
        tokens = { BOT_TOKEN },
        apiUrl = "https://api.test",
        webUrl = "https://web.test",
    )
}

fun MockRequestHandleScope.json(
    body: String,
    status: HttpStatusCode = HttpStatusCode.OK,
    extraHeaders: Map<String, String> = emptyMap(),
): HttpResponseData = respond(
    content = body,
    status = status,
    headers = headersOf(
        *(
            listOf(HttpHeaders.ContentType to listOf("application/json")) +
                extraHeaders.map { (key, value) -> key to listOf(value) }
            ).toTypedArray(),
    ),
)

val HttpRequestData.bodyText: String
    get() = when (val content = body) {
        is OutgoingContent.ByteArrayContent -> content.bytes().decodeToString()
        else -> ""
    }
