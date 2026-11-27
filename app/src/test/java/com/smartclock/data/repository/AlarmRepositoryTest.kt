package com.smartclock.data.repository

import com.smartclock.data.local.AlarmDao
import com.smartclock.data.local.AlarmEntity
import com.smartclock.data.local.TransactionRunner
import com.smartclock.data.remote.RemoteAlarmPullResult
import com.smartclock.domain.model.Alarm
import com.smartclock.domain.model.AlarmType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlarmRepositoryTest {

    @Test
    fun `batch save in same millisecond generates distinct negative local ids`() = runTest {
        val dao = FakeAlarmDao()
        val fixedNow = 1_750_000_000_000L
        val repo = createRepository(dao = dao, nowProvider = { fixedNow })

        val id1 = repo.save(sampleAlarm(title = "早起吃药"))
        val id2 = repo.save(sampleAlarm(title = "中午吃药"))
        val id3 = repo.save(sampleAlarm(title = "晚上吃药"))

        assertTrue(id1 < 0L)
        assertTrue(id2 < 0L)
        assertTrue(id3 < 0L)
        assertEquals(3, setOf(id1, id2, id3).size)
        assertEquals(3, repo.getAllAlarms(1L).size)
    }

    @Test
    fun `save advances updatedAt monotonically when device clock lags behind existing record`() = runTest {
        val dao = FakeAlarmDao()
        var currentNow = 20_000L
        val repo = createRepository(dao = dao, nowProvider = { currentNow })

        val id = repo.save(sampleAlarm(id = 10L, updatedAt = 50_000L, title = "旧标题"))
        assertEquals(10L, id)
        assertEquals(50_001L, dao.getById(10L)?.updatedAt)

        currentNow = 10_000L
        repo.setEnabled(10L, false)
        assertEquals(50_002L, dao.getById(10L)?.updatedAt)
    }

    @Test
    fun `pushPending remaps negative local id across references in transaction`() = runTest {
        val dao = FakeAlarmDao()
        val remapper = RecordingRemapper()
        val txRunner = CountingTransactionRunner()
        val remote = FakeRemoteGateway(
            onPush = { pushed ->
                pushed.map { it.copy(id = 101L, updatedAt = 9_000L) }
            }
        )
        val repo = createRepository(
            dao = dao,
            remoteGateway = remote,
            remapper = remapper,
            transactionRunner = txRunner,
            nowProvider = { 5_000L }
        )

        val localId = repo.save(sampleAlarm(title = "测试同步", clientUuid = "uuid-1"))
        assertTrue(localId < 0L)

        val delta = repo.pushPending(1L)

        assertEquals(1, txRunner.transactionCount)
        assertEquals(1, delta.itemCount)
        assertEquals(listOf(localId to 101L), remapper.remapped)
        assertNull(dao.getById(localId))
        val synced = dao.getById(101L)
        assertNotNull(synced)
        assertEquals(0, synced?.syncStatus)
        assertEquals(setOf(localId, 101L), delta.affectedAlarmIds)
    }

    @Test
    fun `pushPending preserves concurrent local edit while remapping to server id`() = runTest {
        val dao = FakeAlarmDao()
        val remapper = RecordingRemapper()
        var currentNow = 5_000L
        lateinit var repo: AlarmRepository
        val remote = FakeRemoteGateway(
            onPush = { pushed ->
                // Simulate user editing the alarm while network push is in flight.
                currentNow = 6_000L
                val existing = dao.getByClientUuid("uuid-concurrent")!!
                dao.upsert(existing.copy(title = "最新本地标题", updatedAt = 6_000L, syncStatus = 1))
                pushed.map { it.copy(id = 202L, title = "旧推送标题", updatedAt = 5_500L) }
            }
        )
        repo = createRepository(
            dao = dao,
            remoteGateway = remote,
            remapper = remapper,
            nowProvider = { currentNow }
        )

        val localId = repo.save(sampleAlarm(title = "旧推送标题", clientUuid = "uuid-concurrent"))
        repo.pushPending(1L)

        assertEquals(listOf(localId to 202L), remapper.remapped)
        assertNull(dao.getById(localId))
        val preserved = dao.getById(202L)
        assertNotNull(preserved)
        assertEquals("最新本地标题", preserved?.title)
        assertEquals(1, preserved?.syncStatus)
        assertEquals(6_000L, preserved?.updatedAt)
    }

    @Test
    fun `pullRemote advances persisted pull cursor even when only soft deletes are returned`() = runTest {
        val dao = FakeAlarmDao()
        val remapper = RecordingRemapper()
        val cursorStore = InMemoryCursorStore()
        var pullCount = 0
        val seenSince = mutableListOf<Long>()
        val remote = FakeRemoteGateway(
            onPull = { _, since ->
                seenSince += since
                pullCount++
                if (pullCount == 1) {
                    RemoteAlarmPullResult(
                        alarms = listOf(
                            sampleAlarm(
                                id = 303L,
                                clientUuid = "uuid-del",
                                title = "将被删除",
                                status = 1,
                                updatedAt = 80_000L
                            )
                        ),
                        serverTimeMillis = 85_000L
                    )
                } else {
                    RemoteAlarmPullResult(alarms = emptyList(), serverTimeMillis = 90_000L)
                }
            }
        )
        val repo = createRepository(
            dao = dao,
            remoteGateway = remote,
            remapper = remapper,
            cursorStore = cursorStore
        )

        dao.upsert(
            AlarmEntity(
                id = 303L,
                clientUuid = "uuid-del",
                userId = 1L,
                type = AlarmType.ONCE.code,
                title = "将被删除",
                note = null,
                triggerTime = 100_000L,
                durationSec = null,
                repeatWeekdays = 0,
                repeatMonthDays = 0,
                anniversaryCalendar = 0,
                advanceNotifyDays = null,
                ringtone = null,
                vibrate = 1,
                volumeFade = 0,
                snoozeMinutes = 5,
                label = null,
                color = null,
                enabled = 1,
                startDate = null,
                endDate = null,
                scheduleMode = 0,
                alertPolicy = 0,
                timeAnchorMode = 0,
                intervalMonths = 1,
                intervalYears = 1,
                nextOverrideMode = 0,
                nextOverrideAnchorDate = null,
                nextOverrideAnchorTriggerAt = null,
                nextOverrideTriggerAt = null,
                templateId = null,
                status = 0,
                createdAt = 10_000L,
                updatedAt = 70_000L,
                syncStatus = 0
            )
        )

        repo.pullRemote(1L)
        assertNull(dao.getById(303L))
        assertEquals(listOf(303L), remapper.canceledOccurrences)
        assertEquals(listOf(303L), remapper.clearedCountdowns)
        assertEquals(85_000L, cursorStore.lastPullCursor(1L))

        repo.pullRemote(1L)
        assertEquals(listOf(70_000L, 85_000L), seenSince)
        assertEquals(90_000L, cursorStore.lastPullCursor(1L))
        assertNotEquals(0L, seenSince.last())
    }

    private fun createRepository(
        dao: AlarmDao = FakeAlarmDao(),
        remoteGateway: AlarmRemoteSyncGateway = FakeRemoteGateway(),
        remapper: AlarmReferenceRemapper = RecordingRemapper(),
        cursorStore: AlarmPullCursorStore = InMemoryCursorStore(),
        transactionRunner: TransactionRunner = CountingTransactionRunner(),
        nowProvider: () -> Long = { 10_000L }
    ): AlarmRepository = AlarmRepository(
        dao = dao,
        remoteGateway = remoteGateway,
        referenceRemapper = remapper,
        cursorStore = cursorStore,
        transactionRunner = transactionRunner,
        nowProvider = nowProvider
    )

    private fun sampleAlarm(
        id: Long = 0L,
        clientUuid: String = "",
        title: String = "提醒",
        status: Int = 0,
        updatedAt: Long = 1_000L
    ): Alarm = Alarm(
        id = id,
        clientUuid = clientUuid,
        userId = 1L,
        type = AlarmType.ONCE,
        title = title,
        triggerTime = 999_999L,
        status = status,
        createdAt = 1_000L,
        updatedAt = updatedAt
    )

    private class CountingTransactionRunner : TransactionRunner {
        var transactionCount = 0
        override suspend fun <T> runInTransaction(block: suspend () -> T): T {
            transactionCount++
            return block()
        }
    }

    private class RecordingRemapper : AlarmReferenceRemapper {
        val remapped = mutableListOf<Pair<Long, Long>>()
        val canceledOccurrences = mutableListOf<Long>()
        val clearedCountdowns = mutableListOf<Long>()

        override suspend fun remapAlarmReferences(oldAlarmId: Long, newAlarmId: Long) {
            remapped += oldAlarmId to newAlarmId
        }

        override suspend fun cancelPendingOccurrences(alarmId: Long) {
            canceledOccurrences += alarmId
        }

        override suspend fun clearCountdownIfMatches(alarmId: Long) {
            clearedCountdowns += alarmId
        }
    }

    private class InMemoryCursorStore : AlarmPullCursorStore {
        private val cursors = mutableMapOf<Long, Long>()

        override suspend fun lastPullCursor(userId: Long): Long? = cursors[userId]

        override suspend fun setLastPullCursor(userId: Long, cursorMillis: Long) {
            cursors[userId] = cursorMillis
        }
    }

    private class FakeRemoteGateway(
        private val onPush: suspend (List<Alarm>) -> List<Alarm> = { it },
        private val onPull: suspend (Long, Long) -> RemoteAlarmPullResult = { _, _ ->
            RemoteAlarmPullResult(emptyList(), null)
        }
    ) : AlarmRemoteSyncGateway {
        override suspend fun pushAlarms(alarms: List<Alarm>): List<Alarm> = onPush(alarms)
        override suspend fun fetchSinceWithCursor(userId: Long, since: Long): RemoteAlarmPullResult =
            onPull(userId, since)
    }

    private class FakeAlarmDao : AlarmDao {
        private val state = MutableStateFlow<Map<Long, AlarmEntity>>(linkedMapOf())

        override fun observeAlarms(userId: Long): Flow<List<AlarmEntity>> =
            state.map { map ->
                map.values
                    .filter { it.userId == userId && it.status == 0 }
                    .sortedBy { it.triggerTime ?: Long.MAX_VALUE }
            }

        override suspend fun getEnabledAlarms(userId: Long): List<AlarmEntity> =
            state.value.values.filter { it.userId == userId && it.enabled == 1 && it.status == 0 }

        override suspend fun getAllAlarms(userId: Long): List<AlarmEntity> =
            state.value.values.filter { it.userId == userId && it.status == 0 }

        override suspend fun getById(id: Long): AlarmEntity? = state.value[id]

        override suspend fun getByClientUuid(clientUuid: String): AlarmEntity? =
            state.value.values.firstOrNull { it.clientUuid == clientUuid }

        override suspend fun getPendingSync(userId: Long): List<AlarmEntity> =
            state.value.values.filter { it.userId == userId && it.syncStatus != 0 }

        override suspend fun countPendingUpserts(userId: Long): Int =
            state.value.values.count { it.userId == userId && it.syncStatus == 1 }

        override suspend fun countPendingDeletes(userId: Long): Int =
            state.value.values.count { it.userId == userId && it.syncStatus == 2 }

        override fun observePendingChangeCount(userId: Long): Flow<Int> =
            state.map { map -> map.values.count { it.userId == userId && it.syncStatus != 0 } }

        override suspend fun claimLocalAlarms(userId: Long): Int {
            var count = 0
            val next = linkedMapOf<Long, AlarmEntity>()
            state.value.forEach { (id, entity) ->
                if (entity.userId == 0L && entity.status == 0) {
                    count++
                    next[id] = entity.copy(userId = userId, syncStatus = 1)
                } else {
                    next[id] = entity
                }
            }
            state.value = next
            return count
        }

        override suspend fun upsert(alarm: AlarmEntity) {
            val next = LinkedHashMap(state.value)
            next[alarm.id] = alarm
            state.value = next
        }

        override suspend fun upsertAll(alarms: List<AlarmEntity>) {
            val next = LinkedHashMap(state.value)
            alarms.forEach { next[it.id] = it }
            state.value = next
        }

        override suspend fun update(alarm: AlarmEntity) = upsert(alarm)

        override suspend fun setEnabled(id: Long, enabled: Int, now: Long) {
            val current = state.value[id] ?: return
            upsert(current.copy(enabled = enabled, updatedAt = now, syncStatus = 1))
        }

        override suspend fun markDeleted(id: Long, now: Long) {
            val current = state.value[id] ?: return
            upsert(current.copy(status = 1, syncStatus = 2, updatedAt = now))
        }

        override suspend fun clearNextOverride(id: Long, now: Long) {
            val current = state.value[id] ?: return
            upsert(
                current.copy(
                    nextOverrideMode = 0,
                    nextOverrideAnchorDate = null,
                    nextOverrideAnchorTriggerAt = null,
                    nextOverrideTriggerAt = null,
                    updatedAt = now,
                    syncStatus = 1
                )
            )
        }

        override suspend fun markSynced(id: Long) {
            val current = state.value[id] ?: return
            upsert(current.copy(syncStatus = 0))
        }

        override suspend fun hardDelete(id: Long) {
            val next = LinkedHashMap(state.value)
            next.remove(id)
            state.value = next
        }

        override suspend fun hardDeleteByClientUuid(clientUuid: String) {
            val next = LinkedHashMap(state.value)
            next.entries.removeIf { it.value.clientUuid == clientUuid }
            state.value = next
        }

        override suspend fun lastSyncedAt(userId: Long): Long? =
            state.value.values
                .filter { it.userId == userId && it.syncStatus == 0 }
                .maxOfOrNull { it.updatedAt }
    }
}
