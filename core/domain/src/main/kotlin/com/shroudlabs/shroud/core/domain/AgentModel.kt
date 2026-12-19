package com.shroudlabs.shroud.core.domain

/**
 * The Claude models the user can pick for the agent, with Anthropic's list prices in US dollars
 * per million tokens (checked 2026-12-19). Cache writes use the 5-minute TTL price.
 */
enum class AgentModel(
    val apiId: String,
    val inputPrice: Double,
    val outputPrice: Double,
    val cacheReadPrice: Double,
    val cacheWritePrice: Double,
) {
    Opus("claude-opus-5-5", inputPrice = 4.0, outputPrice = 20.0, cacheReadPrice = 0.20, cacheWritePrice = 5.0),
    Sonnet("claude-sonnet-5-5", inputPrice = 2.0, outputPrice = 10.0, cacheReadPrice = 0.10, cacheWritePrice = 2.5),
    Fable("claude-fable-5-2", inputPrice = 8.0, outputPrice = 40.0, cacheReadPrice = 0.20, cacheWritePrice = 10.0),
    ;

    fun estimatedCostUsd(usage: TokenUsage): Double =
        (
            usage.inputTokens * inputPrice +
                usage.outputTokens * outputPrice +
                usage.cacheReadTokens * cacheReadPrice +
                usage.cacheWriteTokens * cacheWritePrice
            ) / TOKENS_PER_PRICE_UNIT

    companion object {
        val Default = Opus

        fun fromApiId(id: String?): AgentModel? = entries.firstOrNull { it.apiId == id }

        private const val TOKENS_PER_PRICE_UNIT = 1_000_000.0
    }
}

data class TokenUsage(
    val inputTokens: Long = 0,
    val outputTokens: Long = 0,
    val cacheReadTokens: Long = 0,
    val cacheWriteTokens: Long = 0,
) {
    val totalTokens: Long get() = inputTokens + outputTokens + cacheReadTokens + cacheWriteTokens

    operator fun plus(other: TokenUsage) = TokenUsage(
        inputTokens = inputTokens + other.inputTokens,
        outputTokens = outputTokens + other.outputTokens,
        cacheReadTokens = cacheReadTokens + other.cacheReadTokens,
        cacheWriteTokens = cacheWriteTokens + other.cacheWriteTokens,
    )
}
