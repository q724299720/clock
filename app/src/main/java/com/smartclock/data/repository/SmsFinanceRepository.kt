package com.smartclock.data.repository

import android.content.Context
import com.smartclock.data.local.BankSpendRow
import com.smartclock.data.local.MonthlySpendRow
import com.smartclock.data.local.SessionStore
import com.smartclock.data.local.SmsBillEntity
import com.smartclock.data.local.SmsFinanceDao
import com.smartclock.data.local.SmsFinanceMetaStore
import com.smartclock.data.local.SmsFinanceScanner
import com.smartclock.data.local.SmsScanMeta
import com.smartclock.data.local.SmsTransactionEntity
import com.smartclock.data.local.TransactionRunner
import com.smartclock.data.sync.SyncScheduler
import com.smartclock.domain.model.Alarm
import com.smartclock.domain.model.AlarmTemplateIds
import com.smartclock.domain.model.AlarmType
import com.smartclock.domain.model.AlertPolicy
import com.smartclock.domain.model.BankSpendSummary
import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.MonthlySpendSummary
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.SmsTransaction
import com.smartclock.domain.model.SmsTxType
import com.smartclock.domain.model.formatYuan
import com.smartclock.domain.model.formatYuanPlain
import com.smartclock.service.AlarmScheduler
import com.smartclock.util.BillReminderScheduleCalculator
import com.smartclock.util.SmsFinanceParser
import com.smartclock.widget.WidgetUpdater
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

data class SmsScanSummary(
    val scannedSmsCount: Int,
    val billCount: Int,
    val transactionCount: Int,
    val autoReconciledPaidCount: Int
)

data class BatchReminderResult(
    val createdCount: Int,
    val skippedCount: Int
)

@Singleton
class SmsFinanceRepository @Inject constructor(
    private val dao: SmsFinanceDao,
    private val scanner: SmsFinanceScanner,
    private val metaStore: SmsFinanceMetaStore,
    private val alarmRepository: AlarmRepository,
    private val alarmScheduler: AlarmScheduler,
    private val sessionStore: SessionStore,
    private val syncScheduler: SyncScheduler,
    private val transactionRunner: TransactionRunner,
    @ApplicationContext private val context: Context
) {
    val scanMeta: StateFlow<SmsScanMeta> = metaStore.meta

    fun observeAllBills(): Flow<List<SmsBill>> =
        dao.observeAllBills().map { list -> list.map { it.toDomain() } }

    fun observeMonthlyTotals(txType: SmsTxType): Flow<List<MonthlySpendSummary>> =
        dao.observeMonthlyTotals(txType.code).map { rows ->
            rows.map(MonthlySpendRow::toDomain)
        }

    fun observeBankTotalsForMonth(txType: SmsTxType, txMonth: String): Flow<List<BankSpendSummary>> =
        dao.observeBankTotalsForMonth(txType.code, txMonth).map { rows ->
            rows.map(BankSpendRow::toDomain)
        }

    fun observeBankTotalsAll(txType: SmsTxType): Flow<List<BankSpendSummary>> =
        dao.observeBankTotalsAll(txType.code).map { rows ->
            rows.map(BankSpendRow::toDomain)
        }

    fun observeTransactionsForMonth(txType: SmsTxType, txMonth: String): Flow<List<SmsTransaction>> =
        dao.observeTransactionsForMonth(txType.code, txMonth).map { list ->
            list.map { it.toDomain() }
        }

    fun observeAllTransactions(txType: SmsTxType): Flow<List<SmsTransaction>> =
        dao.observeAllTransactions(txType.code).map { list ->
            list.map { it.toDomain() }
        }

    /**
     * Scans local SMS inbox, parses bills & credit card spending strictly on-device,
     * reconciles paid-off notifications, and persists to local Room tables.
     * Does NOT automatically create alarms — user triggers one-tap or per-bill reminder creation.
     */
    suspend fun scanLocalSms(monthsBack: Int = 12): SmsScanSummary {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val sinceMillis = if (monthsBack > 0) {
            LocalDate.now(zone)
                .minusMonths(monthsBack.toLong())
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
        } else {
            0L
        }

        val rawMessages = scanner.readInboxMessages(sinceMillis)
        val parsed = withContext(Dispatchers.Default) {
            SmsFinanceParser.parseBatch(rawMessages, zone)
        }

        var autoReconciledPaid = 0
        val alarmIdsToDisable = mutableListOf<Long>()

        transactionRunner.runInTransaction {
            val existingByKey = dao.getAllBills().associateBy { it.dedupKey }

            val mergedBills = parsed.bills.map { item ->
                val existing = existingByKey[item.dedupKey]
                val wasPaid = existing?.isPaid == 1
                val nowPaid = wasPaid || item.isPaid
                if (!wasPaid && item.isPaid) {
                    autoReconciledPaid++
                    existing?.linkedAlarmId?.let { alarmIdsToDisable += it }
                }
                SmsBillEntity(
                    id = existing?.id ?: 0L,
                    dedupKey = item.dedupKey,
                    smsId = item.smsId,
                    smsDate = item.smsDate,
                    category = item.category.code,
                    institution = item.institution,
                    cardLast4 = item.cardLast4,
                    amountCents = item.amountCents,
                    minPayCents = item.minPayCents,
                    dueDateEpochDay = item.dueDate?.toEpochDay(),
                    billMonth = item.billMonth,
                    isPaid = if (nowPaid) 1 else 0,
                    linkedAlarmId = existing?.linkedAlarmId,
                    rawSnippet = item.rawSnippet,
                    updatedAt = now
                )
            }

            if (mergedBills.isNotEmpty()) {
                dao.upsertBills(mergedBills)
            }

            // Replace transactions snapshot cleanly for current scan window
            dao.deleteAllTransactions()
            if (parsed.transactions.isNotEmpty()) {
                dao.upsertTransactions(
                    parsed.transactions.map { tx ->
                        SmsTransactionEntity(
                            dedupKey = tx.dedupKey,
                            smsId = tx.smsId,
                            bankName = tx.bankName,
                            cardLast4 = tx.cardLast4,
                            amountCents = tx.amountCents,
                            txTime = tx.txTime,
                            txMonth = tx.txMonth,
                            txType = tx.txType.code,
                            summary = tx.summary
                        )
                    }
                )
            }
        }

        // Disable reminders linked to bills that were just auto-reconciled as paid
        if (alarmIdsToDisable.isNotEmpty()) {
            alarmIdsToDisable.distinct().forEach { alarmId ->
                disableLinkedAlarmIfPresent(alarmId)
            }
            scheduleCloudSyncIfLoggedIn()
            WidgetUpdater.updateAll(context)
        }

        metaStore.save(
            SmsScanMeta(
                lastScanAt = now,
                scannedSmsCount = parsed.scannedCount,
                extractedBillCount = parsed.bills.size,
                extractedTxCount = parsed.transactions.size,
                scanWindowMonths = monthsBack
            )
        )

        return SmsScanSummary(
            scannedSmsCount = parsed.scannedCount,
            billCount = parsed.bills.size,
            transactionCount = parsed.transactions.size,
            autoReconciledPaidCount = autoReconciledPaid
        )
    }

    /**
     * Creates (or re-enables) a "1 day before due date at 09:00" reminder for a single bill.
     * Note: Never puts raw SMS body into Alarm.note so cloud sync never receives raw SMS text.
     */
    suspend fun createReminderForBill(bill: SmsBill): Long {
        val now = System.currentTimeMillis()
        val existingAlarmId = bill.linkedAlarmId
        if (existingAlarmId != null) {
            val existingAlarm = alarmRepository.getById(existingAlarmId)
            if (existingAlarm != null && existingAlarm.status == 0) {
                if (!existingAlarm.enabled) {
                    alarmRepository.setEnabled(existingAlarm.id, true)
                    alarmRepository.getById(existingAlarm.id)?.let { alarmScheduler.schedule(it) }
                    scheduleCloudSyncIfLoggedIn()
                    WidgetUpdater.updateAll(context)
                }
                return existingAlarm.id
            }
        }

        val userId = sessionStore.userIdFlow.first()
        val triggerMillis = BillReminderScheduleCalculator.computeReminderTimeMillis(
            dueDate = bill.dueDate,
            nowMillis = now
        )
        val alarm = buildAlarmForBill(bill, userId, triggerMillis, now)
        val savedId = alarmRepository.save(alarm)
        val saved = alarmRepository.getById(savedId)
        if (saved != null) {
            alarmScheduler.schedule(saved)
        }
        dao.updateLinkedAlarmId(bill.id, savedId, now)
        scheduleCloudSyncIfLoggedIn()
        WidgetUpdater.updateAll(context)
        return savedId
    }

    suspend fun createRemindersForBills(bills: List<SmsBill>): BatchReminderResult {
        var created = 0
        var skipped = 0
        val now = System.currentTimeMillis()
        val userId = sessionStore.userIdFlow.first()

        for (bill in bills) {
            if (bill.isPaid) {
                skipped++
                continue
            }
            val existingAlarm = bill.linkedAlarmId?.let { alarmRepository.getById(it) }
            if (existingAlarm != null && existingAlarm.status == 0 && existingAlarm.enabled) {
                skipped++
                continue
            }
            val triggerMillis = BillReminderScheduleCalculator.computeReminderTimeMillis(
                dueDate = bill.dueDate,
                nowMillis = now
            )
            val alarm = buildAlarmForBill(bill, userId, triggerMillis, now)
            val savedId = alarmRepository.save(alarm)
            alarmRepository.getById(savedId)?.let { alarmScheduler.schedule(it) }
            dao.updateLinkedAlarmId(bill.id, savedId, now)
            created++
        }

        if (created > 0) {
            scheduleCloudSyncIfLoggedIn()
            WidgetUpdater.updateAll(context)
        }
        return BatchReminderResult(createdCount = created, skippedCount = skipped)
    }

    suspend fun setBillPaid(bill: SmsBill, paid: Boolean) {
        val now = System.currentTimeMillis()
        dao.markBillPaid(bill.id, if (paid) 1 else 0, now)
        if (paid && bill.linkedAlarmId != null) {
            disableLinkedAlarmIfPresent(bill.linkedAlarmId)
            scheduleCloudSyncIfLoggedIn()
            WidgetUpdater.updateAll(context)
        }
    }

    suspend fun isBillActionableUnpaid(bill: SmsBill, today: LocalDate = LocalDate.now()): Boolean {
        if (bill.isPaid) return false
        val due = bill.dueDate
        if (due != null) {
            return !due.isBefore(today.minusDays(14))
        }
        val smsDate = Instant.ofEpochMilli(bill.smsDate).atZone(ZoneId.systemDefault()).toLocalDate()
        return !smsDate.isBefore(today.minusDays(30))
    }

    private suspend fun disableLinkedAlarmIfPresent(alarmId: Long) {
        val existing = alarmRepository.getById(alarmId) ?: return
        if (existing.enabled && existing.status == 0) {
            alarmRepository.setEnabled(alarmId, false)
            alarmScheduler.cancel(alarmId)
        }
    }

    private suspend fun scheduleCloudSyncIfLoggedIn() {
        val userId = sessionStore.userIdFlow.first()
        if (userId > 0L) {
            syncScheduler.scheduleDebouncedSync()
        }
    }

    private fun buildAlarmForBill(
        bill: SmsBill,
        userId: Long,
        triggerMillis: Long,
        now: Long
    ): Alarm {
        val verb = when (bill.category) {
            BillCategory.CREDIT_CARD, BillCategory.LOAN -> "还款"
            BillCategory.SUBSCRIPTION -> "续费"
            BillCategory.UTILITY, BillCategory.TELECOM -> "缴费"
        }
        val cardSuffix = bill.cardLast4?.let { "尾号$it" }.orEmpty()
        val amountSuffix = if (bill.amountCents > 0L) "（${formatYuanPlain(bill.amountCents)}元）" else ""
        val title = "$verb：${bill.institution}$cardSuffix$amountSuffix"

        val note = buildString {
            append("分类：").append(bill.category.label)
            append("\n机构：").append(bill.displayTitle)
            append("\n账单月份：").append(bill.billMonth)
            append("\n到期日：").append(bill.dueDate?.toString() ?: "请尽快处理")
            if (bill.amountCents > 0L) {
                append("\n待付金额：").append(formatYuan(bill.amountCents))
            }
            if (bill.minPayCents != null && bill.minPayCents > 0L) {
                append("\n最低还款：").append(formatYuan(bill.minPayCents))
            }
            append("\n来源：本地短信账单识别（提前1天提醒）")
        }

        return Alarm(
            userId = userId,
            type = AlarmType.ONCE,
            title = title,
            note = note,
            triggerTime = triggerMillis,
            vibrate = true,
            volumeFade = false,
            snoozeMinutes = 10,
            label = "账单",
            enabled = true,
            alertPolicy = AlertPolicy.QUIET_REMINDER,
            templateId = if (bill.category == BillCategory.CREDIT_CARD) AlarmTemplateIds.CREDIT_CARD else null,
            createdAt = now,
            updatedAt = now
        )
    }
}

private fun SmsBillEntity.toDomain(): SmsBill = SmsBill(
    id = id,
    dedupKey = dedupKey,
    smsId = smsId,
    smsDate = smsDate,
    category = BillCategory.fromCode(category),
    institution = institution,
    cardLast4 = cardLast4,
    amountCents = amountCents,
    minPayCents = minPayCents,
    dueDate = dueDateEpochDay?.let { LocalDate.ofEpochDay(it) },
    billMonth = billMonth,
    isPaid = isPaid == 1,
    linkedAlarmId = linkedAlarmId,
    rawSnippet = rawSnippet,
    updatedAt = updatedAt
)

private fun SmsTransactionEntity.toDomain(): SmsTransaction = SmsTransaction(
    id = id,
    dedupKey = dedupKey,
    smsId = smsId,
    bankName = bankName,
    cardLast4 = cardLast4,
    amountCents = amountCents,
    txTime = txTime,
    txMonth = txMonth,
    txType = SmsTxType.entries.firstOrNull { it.code == txType } ?: SmsTxType.SPEND,
    summary = summary
)

private fun MonthlySpendRow.toDomain(): MonthlySpendSummary = MonthlySpendSummary(
    txMonth = txMonth,
    totalCents = totalCents,
    txCount = txCount
)

private fun BankSpendRow.toDomain(): BankSpendSummary = BankSpendSummary(
    bankName = bankName,
    totalCents = totalCents,
    txCount = txCount
)
