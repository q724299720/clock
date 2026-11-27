package com.smartclock.wear.idempotency

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import com.smartclock.wear.dto.WearJson

private val Context.wearActionIdempotencyDataStore by preferencesDataStore(name = "wear_action_idempotency")

@Singleton
class WearActionIdempotencyStore @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val keyEntries = stringPreferencesKey("entries_json")

    suspend fun contains(actionId: String): Boolean =
        readEntries().containsKey(actionId)

    suspend fun record(actionId: String, at: Long = System.currentTimeMillis()) {
        val pruned = pruneEntries(readEntries() + (actionId to at), System.currentTimeMillis())
        context.wearActionIdempotencyDataStore.edit { prefs ->
            prefs[keyEntries] = WearJson.encodeToString(EntryMap(pruned))
        }
    }

    private suspend fun readEntries(): Map<String, Long> {
        val raw = context.wearActionIdempotencyDataStore.data.first()[keyEntries] ?: return emptyMap()
        return runCatching { WearJson.decodeFromString<EntryMap>(raw).entries }
            .getOrDefault(emptyMap())
            .let { pruneEntries(it, System.currentTimeMillis()) }
    }

    companion object {
        internal const val RETENTION_WINDOW_MILLIS = 7L * 24L * 60L * 60L * 1000L
        internal const val MAX_ENTRIES = 2000

        internal fun pruneEntries(entries: Map<String, Long>, now: Long): Map<String, Long> {
            val fresh = entries
                .filterValues { timestamp -> now - timestamp <= RETENTION_WINDOW_MILLIS }
                .entries
                .sortedByDescending { it.value }
                .take(MAX_ENTRIES)
            return LinkedHashMap<String, Long>().apply {
                fresh.forEach { put(it.key, it.value) }
            }
        }
    }

    @Serializable
    private data class EntryMap(
        val entries: Map<String, Long> = emptyMap()
    )
}
