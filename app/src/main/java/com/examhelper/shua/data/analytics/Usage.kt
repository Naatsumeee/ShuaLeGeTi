package com.examhelper.shua.data.analytics

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneOffset

private val wire = Json { encodeDefaults = true }
internal fun usageBody(rows: List<UsageDay>) = wire.encodeToString(mapOf("days" to rows))

private val zone = ZoneOffset.ofHours(8)
internal fun day(ms: Long) = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()

@Serializable
internal data class UsageDay(
    val date: String, val version: String, val code: Int,
    val revision: Long = 1, val sessions: Int = 1, val seconds: Int = 0,
    val learned: Boolean = false, val features: Set<String>? = null,
    val imports: Map<String,Int> = emptyMap()
)

@Serializable
internal data class UsageState(
    val choice: Boolean? = null, val details: Boolean = false,
    val floor: Long = 0, val id: String? = null, val deleting: Boolean = false,
    val performance: Boolean = false,
    val days: List<UsageDay> = emptyList(), val sent: Map<String, Long> = emptyMap(),
    val lastSyncedAt: Long = 0, val syncFailed: Boolean = false,
    val scheduleVersion: Int = 0,
    val permission: UsagePermission? = null
) {
    fun record(now: Long, version: String, code: Int, start: Boolean = false,
               seconds: Int = 0, feature: String? = null, study: Boolean = false): UsageState {
        if (choice != true || deleting || id == null) return this
        val today = day(now)
        val date = today.toString()
        val recent = days.filter { it.date >= today.minusDays(6).toString() && it.date <= date }
        val old = recent.find { it.date == date }
        val next = UsageDay(date, version, code, old?.revision ?: 1,
            ((old?.sessions ?: 0) + if (start || old == null) 1 else 0).coerceAtMost(86400),
            ((old?.seconds ?: 0) + seconds).coerceAtMost(86400),
            study || old?.learned == true,
            if (details) old?.features.orEmpty() + listOfNotNull(feature) else null,
            old?.imports.orEmpty())
        if (next == old) return this
        return copy(days = recent.filterNot { it.date == date } + next.copy(revision = (old?.revision ?: floor) + 1),
            sent = sent.filterKeys { it >= today.minusDays(6).toString() })
    }

    // Never create a foreground session for a background task.
    fun imported(date: String, sample: ImportSample): UsageState {
        if (choice != true || !performance || deleting) return this
        return copy(days = days.map { row ->
            val key = sample.bucket()
            if (row.date != date || (row.imports.size >= 16 && key !in row.imports)) row
            else row.copy(revision = row.revision + 1, imports = row.imports +
                (key to ((row.imports[key] ?: 0) + 1).coerceAtMost(999)))
        })
    }

    fun pending(now: Long) = days.filter { it.date >= day(now).minusDays(6).toString() &&
        it.date <= day(now).toString() && it.revision > (sent[it.date] ?: 0) }
}