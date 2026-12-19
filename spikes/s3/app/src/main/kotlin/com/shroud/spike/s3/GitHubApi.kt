package com.shroud.spike.s3

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class PullRequest(val number: Int, val htmlUrl: String, val author: String)

class GitHubApi(private val token: String) {

    fun openPullRequest(owner: String, repo: String, head: String, base: String, title: String, body: String): PullRequest {
        val payload = JSONObject()
            .put("title", title)
            .put("head", head)
            .put("base", base)
            .put("body", body)
            .toString()
        val connection = (URL("https://api.github.com/repos/$owner/$repo/pulls").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 30_000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            setRequestProperty("Content-Type", "application/json")
        }
        try {
            connection.outputStream.use { it.write(payload.toByteArray()) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(code == 201) { "PR create failed: HTTP $code ${JSONObject(text).optString("message")}" }
            val json = JSONObject(text)
            return PullRequest(
                number = json.getInt("number"),
                htmlUrl = json.getString("html_url"),
                author = json.getJSONObject("user").getString("login"),
            )
        } finally {
            connection.disconnect()
        }
    }
}
