package com.shroudlabs.shroud.engine.agent

import com.anthropic.client.AnthropicClient
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.helpers.BetaMessageAccumulator
import com.anthropic.models.beta.messages.BetaMessage
import com.anthropic.models.beta.messages.MessageCreateParams
import java.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible

/** One model turn. A seam so the loop can be tested without the network. */
internal fun interface ClaudeGateway {
    suspend fun turn(apiKey: String, params: MessageCreateParams): BetaMessage
}

/** Streams each turn (long outputs would hit HTTP timeouts otherwise) and returns the accumulated message. */
internal class StreamingClaudeGateway(private val ioDispatcher: CoroutineDispatcher) : ClaudeGateway {
    private var cached: Pair<String, AnthropicClient>? = null

    override suspend fun turn(apiKey: String, params: MessageCreateParams): BetaMessage = coroutineScope {
        val stream = client(apiKey).beta().messages().createStreaming(params)
        // OkHttp ignores thread interrupts while reading, so closing the response is what unblocks a cancelled turn.
        val closer = launch { try { awaitCancellation() } finally { stream.close() } }
        try {
            runInterruptible(ioDispatcher) {
                val accumulator = BetaMessageAccumulator.create()
                stream.stream().forEach { accumulator.accumulate(it) }
                accumulator.message()
            }
        } finally {
            closer.cancel()
        }
    }

    @Synchronized
    private fun client(apiKey: String): AnthropicClient {
        cached?.let { (key, client) -> if (key == apiKey) return client else client.close() }
        return AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .maxRetries(MAX_RETRIES)
            .timeout(Duration.ofMinutes(TIMEOUT_MINUTES))
            .build()
            .also { cached = apiKey to it }
    }

    private companion object {
        const val MAX_RETRIES = 2
        const val TIMEOUT_MINUTES = 10L
    }
}
