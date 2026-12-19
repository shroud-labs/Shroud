package com.shroudlabs.shroud.engine.agent

import co.touchlab.kermit.Logger
import com.anthropic.client.okhttp.AnthropicOkHttpClient
import com.anthropic.errors.AnthropicIoException
import com.anthropic.errors.AnthropicServiceException
import com.anthropic.errors.PermissionDeniedException
import com.anthropic.errors.UnauthorizedException
import com.shroudlabs.shroud.core.domain.AgentModel
import java.time.Duration
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.runInterruptible

enum class KeyCheck { Valid, Rejected, Offline, Failed }

/** Checks a pasted Anthropic API key with a free models lookup before Shroud stores it. */
class ApiKeyVerifier(private val ioDispatcher: CoroutineDispatcher) {
    private val log = Logger.withTag("ApiKeyVerifier")

    suspend fun check(apiKey: String): KeyCheck = runInterruptible(ioDispatcher) {
        val client = AnthropicOkHttpClient.builder()
            .apiKey(apiKey)
            .maxRetries(1)
            .timeout(Duration.ofSeconds(TIMEOUT_SECONDS))
            .build()
        try {
            client.models().retrieve(AgentModel.Default.apiId)
            KeyCheck.Valid
        } catch (e: UnauthorizedException) {
            KeyCheck.Rejected
        } catch (e: PermissionDeniedException) {
            KeyCheck.Rejected
        } catch (e: AnthropicIoException) {
            KeyCheck.Offline
        } catch (e: AnthropicServiceException) {
            log.w { "Key check failed with HTTP ${e.statusCode()}" }
            KeyCheck.Failed
        } finally {
            client.close()
        }
    }

    private companion object {
        const val TIMEOUT_SECONDS = 20L
    }
}
