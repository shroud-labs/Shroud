package demo.platform

import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngineFactory
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.request.get
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
data class Joke(val id: Int, val setup: String, val punchline: String)

expect fun httpEngine(): HttpClientEngineFactory<*>

fun createHttpClient(): HttpClient = HttpClient(httpEngine()) {
    install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
    install(Logging) { level = LogLevel.INFO }
}

class JokeApi(private val client: HttpClient) {
    suspend fun random(): Joke = client.get("https://official-joke-api.appspot.com/random_joke").body()

    fun decode(text: String): Joke = Json.decodeFromString(Joke.serializer(), text)
}
