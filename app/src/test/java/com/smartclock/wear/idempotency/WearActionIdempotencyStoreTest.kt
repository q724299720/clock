package com.smartclock.wear.idempotency

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WearActionIdempotencyStoreTest {

    @Test
    fun `pruneEntries drops stale items`() {
        val now = 10_000L
        val result = WearActionIdempotencyStore.pruneEntries(
            mapOf(
                "fresh" to now,
                "stale" to now - WearActionIdempotencyStore.RETENTION_WINDOW_MILLIS - 1L
            ),
            now
        )

        assertTrue(result.containsKey("fresh"))
        assertFalse(result.containsKey("stale"))
    }

    @Test
    fun `pruneEntries caps list to max entries keeping newest first`() {
        val now = 1_000_000L
        val entries = LinkedHashMap<String, Long>()
        var index = 0
        while (index < WearActionIdempotencyStore.MAX_ENTRIES + 5) {
            entries["id-$index"] = now - index
            index += 1
        }

        val result = WearActionIdempotencyStore.pruneEntries(entries, now)

        assertEquals(WearActionIdempotencyStore.MAX_ENTRIES, result.size)
        assertTrue(result.containsKey("id-0"))
        assertFalse(result.containsKey("id-${WearActionIdempotencyStore.MAX_ENTRIES + 4}"))
    }
}
