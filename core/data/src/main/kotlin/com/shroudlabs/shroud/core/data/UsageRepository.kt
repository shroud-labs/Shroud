package com.shroudlabs.shroud.core.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import co.touchlab.kermit.Logger
import com.shroudlabs.shroud.core.domain.AgentModel
import com.shroudlabs.shroud.core.domain.TokenUsage
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.time.Clock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** What the agent spent in one calendar month, counted on this phone. */
data class UsageSummary(
    val requests: Int,
    val byModel: Map<AgentModel, TokenUsage>,
) {
    val total: TokenUsage get() = byModel.values.fold(TokenUsage()) { sum, usage -> sum + usage }

    val estimatedCostUsd: Double get() = byModel.entries.sumOf { (model, usage) -> model.estimatedCostUsd(usage) }
}

/**
 * Token counts per month and model, so Settings can estimate the cost of the user's own API key.
 * Only Anthropic's console knows the real bill; this is Shroud's own count.
 */
class UsageRepository(
    private val dataStore: DataStore<Preferences>,
    private val clock: Clock,
    private val zone: () -> ZoneId = ZoneId::systemDefault,
) {
    private val log = Logger.withTag("UsageRepository")

    fun thisMonth(): Flow<UsageSummary> {
        val key = monthKey()
        return dataStore.data.map { prefs -> decode(prefs[key]).toSummary() }
    }

    /** Counts one agent run (a request to change the app). */
    suspend fun recordRequest() {
        update { it.copy(requests = it.requests + 1) }
    }

    suspend fun recordTokens(model: AgentModel, usage: TokenUsage) {
        update { month ->
            val previous = month.models[model.name]?.toUsage() ?: TokenUsage()
            month.copy(models = month.models + (model.name to UsageRecord.of(previous + usage)))
        }
    }

    private suspend fun update(change: (MonthRecord) -> MonthRecord) {
        val key = monthKey()
        dataStore.edit { prefs -> prefs[key] = json.encodeToString(MonthRecord.serializer(), change(decode(prefs[key]))) }
    }

    private fun monthKey(): Preferences.Key<String> {
        val month = java.time.Instant.ofEpochMilli(clock.now().toEpochMilliseconds()).atZone(zone()).format(MONTH)
        return stringPreferencesKey("$PREFIX$month")
    }

    private fun decode(value: String?): MonthRecord = try {
        value?.let { json.decodeFromString(MonthRecord.serializer(), it) } ?: MonthRecord()
    } catch (e: SerializationException) {
        log.w(e) { "Resetting unreadable usage record" }
        MonthRecord()
    } catch (e: IllegalArgumentException) {
        log.w(e) { "Resetting invalid usage record" }
        MonthRecord()
    }

    private fun MonthRecord.toSummary() = UsageSummary(
        requests = requests,
        byModel = models.mapNotNull { (name, record) ->
            AgentModel.entries.firstOrNull { it.name == name }?.let { it to record.toUsage() }
        }.toMap(),
    )

    private companion object {
        const val PREFIX = "usage_"
        val MONTH: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM")
        val json = Json { ignoreUnknownKeys = true }
    }
}

@Serializable
private data class MonthRecord(
    val requests: Int = 0,
    val models: Map<String, UsageRecord> = emptyMap(),
)

@Serializable
private data class UsageRecord(
    val input: Long = 0,
    val output: Long = 0,
    val cacheRead: Long = 0,
    val cacheWrite: Long = 0,
) {
    fun toUsage() = TokenUsage(input, output, cacheRead, cacheWrite)

    companion object {
        fun of(usage: TokenUsage) = UsageRecord(usage.inputTokens, usage.outputTokens, usage.cacheReadTokens, usage.cacheWriteTokens)
    }
}
