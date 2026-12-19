package com.shroudlabs.shroud.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.shroudlabs.shroud.core.domain.AgentModel
import com.shroudlabs.shroud.core.domain.TokenUsage
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.time.Clock
import kotlin.time.Instant
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest

class UsageRepositoryTest {
    private val store = MemoryDataStore()
    private var now = Instant.parse("2026-12-19T10:00:00Z")
    private val clock = object : Clock {
        override fun now() = this@UsageRepositoryTest.now
    }
    private val usage = UsageRepository(store, clock, zone = { ZoneOffset.UTC })

    @Test
    fun sumsTokensPerModelAndEstimatesTheCost() = runTest {
        usage.recordRequest()
        usage.recordTokens(AgentModel.Opus, TokenUsage(inputTokens = 1_000_000, outputTokens = 100_000))
        usage.recordTokens(AgentModel.Opus, TokenUsage(cacheReadTokens = 1_000_000, cacheWriteTokens = 200_000))
        usage.recordTokens(AgentModel.Sonnet, TokenUsage(outputTokens = 1_000_000))

        val month = usage.thisMonth().first()

        assertEquals(1, month.requests)
        assertEquals(TokenUsage(1_000_000, 100_000, 1_000_000, 200_000), month.byModel[AgentModel.Opus])
        // Opus: 4 + 2 (output) + 0.2 (cache read) + 1 (cache write); Sonnet: 10 (output).
        assertEquals(17.2, month.estimatedCostUsd, 1e-9)
        assertEquals(TokenUsage(1_000_000, 1_100_000, 1_000_000, 200_000), month.total)
    }

    @Test
    fun aNewMonthStartsFromZero() = runTest {
        usage.recordRequest()
        usage.recordTokens(AgentModel.Fable, TokenUsage(inputTokens = 10))
        now = Instant.parse("2027-01-01T00:00:00Z")

        val month = usage.thisMonth().first()

        assertEquals(0, month.requests)
        assertEquals(0.0, month.estimatedCostUsd)
    }
}

private class MemoryDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        transform(state.value).also { state.value = it }
}
