package com.smartclock.data.repository

import com.smartclock.data.local.AlarmDao
import com.smartclock.data.local.AlarmEntity
import com.smartclock.data.local.CountdownRuntimeStore
import com.smartclock.data.local.SmsFinanceDao
import com.smartclock.data.local.TransactionRunner
import com.smartclock.data.local.toDomain
import com.smartclock.data.local.toEntity
import com.smartclock.data.remote.AlarmRemoteDataSource
import com.smartclock.data.remote.RemoteAlarmPullResult
import com.smartclock.data.sync.AlarmSyncDelta
import com.smartclock.data.sync.SyncStateStore
import com.smartclock.domain.model.Alarm
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

internal interface AlarmRemoteSyncGateway {
    suspend fun pushAlarms(alarms: List<Alarm>): List<Alarm>
    suspend fun fetchSinceWithCursor(userId: Long, since: Long): RemoteAlarmPullResult
}

internal interface AlarmReferenceRemapper {
    suspend fun remapAlarmReferences(oldAlarmId: Long, newAlarmId: Long)
    suspend fun cancelPendingOccurrences(alarmId: Long)
    suspend fun clearCountdownIfMatches(alarmId: Long)
}

internal interface AlarmPullCursorStore {
    suspend fun lastPullCursor(userId: Long): Long?
    suspend fun setLastPullCursor(userId: Long, cursorMillis: Long)
}

@Singleton
class AlarmRepository internal constructor(
    private val dao: AlarmDao,
    private val remoteGateway: AlarmRemoteSyncGateway,
    private val referenceRemapper: AlarmReferenceRemapper,
    private val cursorStore: AlarmPullCursorStore,
    private val transactionRunner: TransactionRunner,
    private val nowProvider: () -> Long
) {
    @Inject
    constructor(
        dao: AlarmDao,
        remote: AlarmRemoteDataSource,
        alarmLogRepository: AlarmLogRepository,
        occurrenceRepository: AlarmOccurrenceRepository,
        countdownStore: CountdownRuntimeStore,
        smsFinanceDao: SmsFinanceDao,
        syncStateStore: SyncStateStore,
        transactionRunner: TransactionRunner
    ) : this(
        dao = dao,
        remoteGateway = object : AlarmRemoteSyncGateway {
            override suspend fun pushAlarms(alarms: List<Alarm>): List<Alarm> =
                remote.pushAlarms(alarms)

            override suspend fun fetchSinceWithCursor(userId: Long, since: Long): RemoteAlarmPullResult =
                remote.fetchSinceWithCursor(userId, since)
        },
        referenceRemapper = object : AlarmReferenceRemapper {
            override suspend fun remapAlarmReferences(oldAlarmId: Long, newAlarmId: Long) {
                alarmLogRepository.remapAlarmReferences(oldAlarmId, newAlarmId)
                occurrenceRepository.remapAlarmReferences(oldAlarmId, newAlarmId)
                countdownStore.remapAlarmId(oldAlarmId, newAlarmId)
                smsFinanceDao.remapLinkedAlarmId(oldAlarmId, newAlarmId)
            }

            override suspend fun cancelPendingOccurrences(alarmId: Long) {
                occurrenceRepository.cancelPendingForAlarm(alarmId)
            }

            override suspend fun clearCountdownIfMatches(alarmId: Long) {
                countdownStore.clearIfMatches(alarmId)
            }
        },
        cursorStore = object : AlarmPullCursorStore {
            override suspend fun lastPullCursor(userId: Long): Long? =
                syncStateStore.lastPullCursor(userId)

            override suspend fun setLastPullCursor(userId: Long, cursorMillis: Long) {
                syncStateStore.setLastPullCursor(userId, cursorMillis)
            }
        },
        transactionRunner = transactionRunner,
        nowProvider = System::currentTimeMillis
    )

    private val lastGeneratedLocalId = AtomicLong(0L)

    fun observeAlarms(userId: Long): Flow<List<Alarm>> =
        dao.observeAlarms(userId).map { list -> list.map { it.toDomain() } }

    suspend fun getById(id: Long): Alarm? = dao.getById(id)?.toDomain()

    suspend fun getEnabledAlarms(userId: Long): List<Alarm> =
        dao.getEnabledAlarms(userId).map { it.toDomain() }

    suspend fun getAllAlarms(userId: Long): List<Alarm> =
        dao.getAllAlarms(userId).map { it.toDomain() }

    suspend fun countPendingUpserts(userId: Long): Int = dao.countPendingUpserts(userId)

    suspend fun countPendingDeletes(userId: Long): Int = dao.countPendingDeletes(userId)

    fun observePendingChangeCount(userId: Long): Flow<Int> = dao.observePendingChangeCount(userId)

    suspend fun save(alarm: Alarm): Long {
        val now = nowProvider()
        val localId = if (alarm.id == 0L) nextLocalId(now) else alarm.id
        val existingUpdatedAt = if (alarm.id != 0L) dao.getById(alarm.id)?.updatedAt ?: 0L else 0L
        val effectiveUpdatedAt = monotonicUpdatedAt(now, maxOf(existingUpdatedAt, alarm.updatedAt))
        val clientUuid = alarm.clientUuid.ifBlank { UUID.randomUUID().toString() }
        val entity = alarm.copy(
            id = localId,
            clientUuid = clientUuid,
            updatedAt = effectiveUpdatedAt
        ).toEntity(syncStatus = 1)
        dao.upsert(entity)
        return localId
    }

    suspend fun claimLocalAlarms(userId: Long): Int = dao.claimLocalAlarms(userId)

    suspend fun setEnabled(id: Long, enabled: Boolean) {
        dao.setEnabled(id, if (enabled) 1 else 0, nextUpdatedAtFor(id))
    }

    suspend fun delete(id: Long) {
        dao.markDeleted(id, nextUpdatedAtFor(id))
    }

    suspend fun clearNextOverride(id: Long) {
        dao.clearNextOverride(id, nextUpdatedAtFor(id))
    }

    suspend fun pushPending(userId: Long): AlarmSyncDelta {
        val pending = dao.getPendingSync(userId)
        if (pending.isEmpty()) return AlarmSyncDelta()

        val synced = remoteGateway.pushAlarms(pending.map(AlarmEntity::toDomain))
        val syncedByUuid = synced.associateBy { it.clientUuid }
        val affectedIds = linkedSetOf<Long>()

        transactionRunner.runInTransaction {
            pending.forEach { snapshot ->
                val remoteAlarm = syncedByUuid[snapshot.clientUuid] ?: return@forEach
                val latest = dao.getByClientUuid(snapshot.clientUuid)
                if (latest == null) {
                    affectedIds += snapshot.id
                    if (remoteAlarm.id > 0L) affectedIds += remoteAlarm.id
                    return@forEach
                }

                val modifiedConcurrently =
                    latest.updatedAt > snapshot.updatedAt || latest.syncStatus != snapshot.syncStatus

                if (modifiedConcurrently) {
                    affectedIds += latest.id
                    if (remoteAlarm.id > 0L && latest.id != remoteAlarm.id) {
                        affectedIds += remoteAlarm.id
                        remapAndReplaceEntity(
                            oldId = latest.id,
                            replacement = latest.copy(id = remoteAlarm.id)
                        )
                    }
                    return@forEach
                }

                affectedIds += latest.id
                if (snapshot.syncStatus == 2) {
                    if (remoteAlarm.id > 0L) affectedIds += remoteAlarm.id
                    referenceRemapper.cancelPendingOccurrences(latest.id)
                    referenceRemapper.clearCountdownIfMatches(latest.id)
                    dao.hardDelete(latest.id)
                    return@forEach
                }

                if (remoteAlarm.id > 0L && latest.id != remoteAlarm.id) {
                    affectedIds += remoteAlarm.id
                    remapAndReplaceEntity(
                        oldId = latest.id,
                        replacement = remoteAlarm.toEntity(syncStatus = 0)
                    )
                } else {
                    affectedIds += remoteAlarm.id
                    dao.upsert(remoteAlarm.toEntity(syncStatus = 0))
                }
            }
        }
        return AlarmSyncDelta(
            affectedAlarmIds = affectedIds,
            itemCount = synced.size
        )
    }

    suspend fun pullRemote(userId: Long): AlarmSyncDelta {
        val storedCursor = cursorStore.lastPullCursor(userId)
        val since = storedCursor ?: dao.lastSyncedAt(userId) ?: 0L
        val pullResult = remoteGateway.fetchSinceWithCursor(userId, since)
        val remoteList = pullResult.alarms
        val affectedIds = linkedSetOf<Long>()

        transactionRunner.runInTransaction {
            remoteList.forEach { remoteAlarm ->
                val existing = dao.getByClientUuid(remoteAlarm.clientUuid)
                existing?.let { affectedIds += it.id }
                if (remoteAlarm.id > 0L) affectedIds += remoteAlarm.id
                if (existing?.syncStatus?.let { it != 0 } == true) {
                    // Local unsynced changes win temporarily. Otherwise a remote stale copy can
                    // resurrect a locally deleted alarm before the delete is pushed successfully.
                    return@forEach
                }
                if (remoteAlarm.status == 1) {
                    existing?.let {
                        referenceRemapper.cancelPendingOccurrences(it.id)
                        referenceRemapper.clearCountdownIfMatches(it.id)
                    }
                    dao.hardDeleteByClientUuid(remoteAlarm.clientUuid)
                } else {
                    if (existing != null && remoteAlarm.id > 0L && existing.id != remoteAlarm.id) {
                        remapAndReplaceEntity(
                            oldId = existing.id,
                            replacement = remoteAlarm.toEntity(syncStatus = 0)
                        )
                    } else {
                        dao.upsert(remoteAlarm.toEntity(syncStatus = 0))
                    }
                }
            }
        }

        val nextCursor = listOfNotNull(
            storedCursor,
            pullResult.serverTimeMillis,
            remoteList.maxOfOrNull { it.updatedAt }
        ).maxOrNull()
        if (nextCursor != null) {
            cursorStore.setLastPullCursor(userId, nextCursor)
        }

        return AlarmSyncDelta(
            affectedAlarmIds = affectedIds,
            itemCount = remoteList.size
        )
    }

    private suspend fun remapAndReplaceEntity(oldId: Long, replacement: AlarmEntity) {
        referenceRemapper.remapAlarmReferences(oldId, replacement.id)
        dao.hardDelete(oldId)
        dao.upsert(replacement)
    }

    private suspend fun nextUpdatedAtFor(id: Long): Long {
        val now = nowProvider()
        val existingUpdatedAt = dao.getById(id)?.updatedAt ?: 0L
        return monotonicUpdatedAt(now, existingUpdatedAt)
    }

    private fun monotonicUpdatedAt(now: Long, existingUpdatedAt: Long): Long =
        if (existingUpdatedAt > 0L) maxOf(now, existingUpdatedAt + 1L) else now

    private fun nextLocalId(now: Long): Long {
        val candidate = -now.coerceAtLeast(1L)
        return lastGeneratedLocalId.updateAndGet { prev ->
            if (prev == 0L || candidate < prev) candidate else prev - 1L
        }
    }
}
