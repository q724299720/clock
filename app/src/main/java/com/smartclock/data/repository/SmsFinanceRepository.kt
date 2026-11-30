package com.smartclock.data.repository

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.smartclock.data.local.BankFeeTargetEntity
import com.smartclock.data.local.BankSpendRow
import com.smartclock.data.local.CreditCardProfileEntity
import com.smartclock.data.local.EmailAccountEntity
import com.smartclock.data.local.FinanceBlockedSourceEntity
import com.smartclock.data.local.ImapEmailClient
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
import com.smartclock.domain.model.EmailAccount
import com.smartclock.domain.model.EmailProvider
import com.smartclock.domain.model.FinanceDataSource
import com.smartclock.domain.model.MonthlySpendSummary
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.SmsTransaction
import com.smartclock.domain.model.SmsTxType
import com.smartclock.domain.model.formatMoney
import com.smartclock.service.AlarmScheduler
import com.smartclock.util.BillReminderScheduleCalculator
import com.smartclock.util.CardCycleSortMode
import com.smartclock.util.CreditCardCycleAdvice
import com.smartclock.util.CreditCardCycleCalculator
import com.smartclock.util.CreditCardProfile
import com.smartclock.util.CryptoUtil
import com.smartclock.util.EmailFinanceParser
import com.smartclock.util.FinanceCrossSourceMerger
import com.smartclock.util.ParsedFinanceBill
import com.smartclock.util.ParsedFinanceTx
import com.smartclock.util.ParsedRepaymentEvent
import com.smartclock.util.SmsFinanceParser
import com.smartclock.widget.WidgetUpdater
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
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
    val scannedEmailCount: Int,
    val billCount: Int,
    val transactionCount: Int,
    val autoReconciledPaidCount: Int,
    val autoCreatedReminderCount: Int,
    val emailErrors: List<String> = emptyList()
)

data class BatchReminderResult(
    val createdCount: Int,
    val skippedCount: Int
)

@Singleton
class SmsFinanceRepository @Inject constructor(
    private val dao: SmsFinanceDao,
    private val scanner: SmsFinanceScanner,
    private val imapClient: ImapEmailClient,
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

    fun observeEmailAccounts(): Flow<List<EmailAccount>> =
        dao.observeEmailAccounts().map { list -> list.map { it.toDomain() } }

    fun observeBlockedSources(): Flow<List<String>> =
        dao.observeBlockedSources().map { list -> list.map { it.institution } }

    fun observeBankFeeTargets(): Flow<Map<String, Int>> =
        dao.observeBankFeeTargets().map { list ->
            list.associate { it.bankName to it.annualTargetSwipes }
        }

    fun observeCurrentYearBankSwipes(year: Int = LocalDate.now().year): Flow<List<BankSpendSummary>> =
        dao.observeBankTotalsForYear("$year-%").map { rows ->
            rows.map(BankSpendRow::toDomain)
        }

    suspend fun setBankFeeTarget(bankName: String, targetSwipes: Int) {
        if (targetSwipes <= 0) {
            dao.deleteBankFeeTarget(bankName)
        } else {
            dao.upsertBankFeeTarget(
                BankFeeTargetEntity(
                    bankName = bankName,
                    annualTargetSwipes = targetSwipes.coerceIn(1, 200),
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
    }

    /**
     * Foreground catch-up safeguard for HarmonyOS / aggressive Android Doze:
     * If daily sync is enabled, today's scheduled sync time (default 09:30) has already passed,
     * and no scan has run since today's scheduled time, runs a silent background sync once.
     */
    suspend fun runDailyCatchUpIfDue(): Boolean {
        val meta = metaStore.meta.value
        if (!meta.dailySyncEnabled) return false

        val hasSmsPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED
        val hasEmail = dao.getEnabledEmailAccounts().isNotEmpty()
        if (!hasSmsPerm && !hasEmail) return false

        val zone = ZoneId.systemDefault()
        val nowZdt = java.time.ZonedDateTime.now(zone)
        val todayScheduled = nowZdt
            .withHour(meta.dailySyncHour.coerceIn(0, 23))
            .withMinute(meta.dailySyncMinute.coerceIn(0, 59))
            .withSecond(0)
            .withNano(0)
        if (nowZdt.isBefore(todayScheduled)) return false

        val scheduledMillis = todayScheduled.toInstant().toEpochMilli()
        val lastRun = maxOf(meta.lastScanAt, meta.lastDailyRunAt)
        if (lastRun >= scheduledMillis) return false

        runCatching {
            scanAllSources(
                monthsBack = 12,
                includeEmail = true,
                fullEmailRescan = false,
                fromDailyWorker = true
            )
        }
        return true
    }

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

    fun observeMonthlyTotalsByTypes(txTypes: List<SmsTxType>): Flow<List<MonthlySpendSummary>> =
        dao.observeMonthlyTotalsByTypes(txTypes.map { it.code }).map { rows ->
            rows.map(MonthlySpendRow::toDomain)
        }

    fun observeBankTotalsForMonthByTypes(txTypes: List<SmsTxType>, txMonth: String): Flow<List<BankSpendSummary>> =
        dao.observeBankTotalsForMonthByTypes(txTypes.map { it.code }, txMonth).map { rows ->
            rows.map(BankSpendRow::toDomain)
        }

    fun observeBankTotalsAllByTypes(txTypes: List<SmsTxType>): Flow<List<BankSpendSummary>> =
        dao.observeBankTotalsAllByTypes(txTypes.map { it.code }).map { rows ->
            rows.map(BankSpendRow::toDomain)
        }

    fun observeTransactionsForMonthByTypes(txTypes: List<SmsTxType>, txMonth: String): Flow<List<SmsTransaction>> =
        dao.observeTransactionsForMonthByTypes(txTypes.map { it.code }, txMonth).map { list ->
            list.map { it.toDomain() }
        }

    fun observeAllTransactionsByTypes(txTypes: List<SmsTxType>): Flow<List<SmsTransaction>> =
        dao.observeAllTransactionsByTypes(txTypes.map { it.code }).map { list ->
            list.map { it.toDomain() }
        }

    // --- Credit Card Billing-Day Profiles & Best-Card-Today Ranking ---

    fun observeCreditCardProfiles(): Flow<List<CreditCardProfile>> =
        dao.observeCreditCardProfiles().map { list -> list.map { it.toDomain() } }

    fun observeCreditCardCycleAdvices(
        sortMode: CardCycleSortMode = CardCycleSortMode.SHORTEST_SINCE_STATEMENT
    ): Flow<List<CreditCardCycleAdvice>> = combine(
        observeAllBills(),
        observeCreditCardProfiles()
    ) { bills, storedProfiles ->
        val mergedProfiles = CreditCardCycleCalculator.inferProfilesFromBills(
            bills = bills,
            existingProfiles = storedProfiles
        )
        CreditCardCycleCalculator.rankForToday(
            profiles = mergedProfiles,
            today = LocalDate.now(),
            sortMode = sortMode
        )
    }

    suspend fun saveCreditCardProfile(
        bankName: String,
        cardLast4: String?,
        statementDay: Int,
        dueDay: Int?,
        graceDays: Int?,
        hidden: Boolean = false
    ) {
        val cleanBank = bankName.trim()
        if (cleanBank.isBlank()) return
        dao.upsertCreditCardProfile(
            CreditCardProfileEntity(
                bankName = cleanBank,
                cardLast4 = cardLast4?.trim()?.takeIf { it.isNotBlank() },
                statementDay = statementDay.coerceIn(1, 31),
                dueDay = dueDay?.coerceIn(1, 31),
                graceDays = graceDays?.coerceIn(12, 35),
                isManual = 1,
                hidden = if (hidden) 1 else 0,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun setCreditCardHidden(bankName: String, hidden: Boolean) {
        val existing = dao.getCreditCardProfiles().firstOrNull { it.bankName == bankName }
        if (existing != null) {
            dao.upsertCreditCardProfile(
                existing.copy(
                    isManual = 1,
                    hidden = if (hidden) 1 else 0,
                    updatedAt = System.currentTimeMillis()
                )
            )
        } else {
            val allBills = dao.getAllBills().map { it.toDomain() }
            val inferred = CreditCardCycleCalculator.inferProfilesFromBills(allBills, emptyList())
                .firstOrNull { it.bankName == bankName }
            if (inferred != null) {
                dao.upsertCreditCardProfile(
                    inferred.copy(isManual = true, hidden = hidden, updatedAt = System.currentTimeMillis()).toEntity()
                )
            }
        }
    }

    suspend fun deleteCreditCardProfile(bankName: String) {
        dao.deleteCreditCardProfile(bankName)
    }

    // --- Email Account Management (100% local, Keystore AES-GCM encrypted) ---

    suspend fun testEmailConnection(
        email: String,
        host: String,
        port: Int,
        authCode: String,
        provider: EmailProvider
    ): Result<Int> = imapClient.testConnection(
        email = email.trim(),
        host = host.trim(),
        port = port,
        password = authCode.trim(),
        provider = provider
    )

    suspend fun saveEmailAccount(
        email: String,
        provider: EmailProvider,
        host: String,
        port: Int,
        authCode: String
    ): Long {
        val now = System.currentTimeMillis()
        val encrypted = CryptoUtil.encrypt(authCode.trim())
        val entity = EmailAccountEntity(
            email = email.trim(),
            provider = provider.code,
            imapHost = host.trim().ifBlank { provider.defaultHost },
            imapPort = port.coerceIn(1, 65535),
            encryptedPassword = encrypted,
            enabled = 1,
            createdAt = now
        )
        return dao.upsertEmailAccount(entity)
    }

    suspend fun deleteEmailAccount(id: Long) {
        dao.deleteEmailAccount(id)
    }

    // --- Settings ---

    fun updateSyncSettings(
        dailySyncEnabled: Boolean,
        dailySyncHour: Int,
        dailySyncMinute: Int,
        autoCreateReminders: Boolean,
        remindHour: Int,
        remindMinute: Int
    ) {
        metaStore.update {
            it.copy(
                dailySyncEnabled = dailySyncEnabled,
                dailySyncHour = dailySyncHour.coerceIn(0, 23),
                dailySyncMinute = dailySyncMinute.coerceIn(0, 59),
                autoCreateReminders = autoCreateReminders,
                remindHour = remindHour.coerceIn(0, 23),
                remindMinute = remindMinute.coerceIn(0, 59)
            )
        }
    }

    fun updateMonthlyBudgetCents(budgetCents: Long) {
        metaStore.update {
            it.copy(monthlyBudgetCents = budgetCents.coerceAtLeast(0L))
        }
    }

    // --- Unified SMS + Email Scan, Cross-Source Merge, 3-Layer Reconciliation & Auto-Reminders ---

    suspend fun scanAllSources(
        monthsBack: Int = 12,
        includeEmail: Boolean = true,
        fullEmailRescan: Boolean = false,
        fromDailyWorker: Boolean = false
    ): SmsScanSummary {
        val now = System.currentTimeMillis()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val sinceMillis = if (monthsBack > 0) {
            today.minusMonths(monthsBack.toLong())
                .atStartOfDay(zone)
                .toInstant()
                .toEpochMilli()
        } else {
            0L
        }

        // 1. Read & parse local SMS (if READ_SMS granted)
        val hasSmsPerm = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.READ_SMS
        ) == PackageManager.PERMISSION_GRANTED

        val smsRaw = if (hasSmsPerm) {
            val rawMessages = scanner.readInboxMessages(sinceMillis)
            withContext(Dispatchers.Default) {
                SmsFinanceParser.extractRaw(rawMessages, zone)
            }
        } else {
            com.smartclock.util.SmsBatchParseResult(emptyList(), emptyList(), emptyList(), 0)
        }

        // 2. Read & parse enabled IMAP email accounts (read-only peek)
        val emailBills = mutableListOf<ParsedFinanceBill>()
        val emailTxs = mutableListOf<ParsedFinanceTx>()
        val emailRepayments = mutableListOf<ParsedRepaymentEvent>()
        val emailErrors = mutableListOf<String>()
        var totalEmailHeaders = 0

        if (includeEmail) {
            val accounts = dao.getEnabledEmailAccounts()
            for (account in accounts) {
                val password = CryptoUtil.decryptStrict(account.encryptedPassword)
                if (password.isNullOrBlank()) {
                    val msg = "授权码解密失败，请重新保存邮箱配置"
                    dao.updateEmailSyncCursor(account.id, account.lastUid, account.lastUidValidity, now, msg)
                    emailErrors += "${account.email}: $msg"
                    continue
                }
                val provider = EmailProvider.fromCode(account.provider)
                val fetchResult = runCatching {
                    imapClient.fetchCandidateEmails(
                        email = account.email,
                        host = account.imapHost,
                        port = account.imapPort,
                        password = password,
                        provider = provider,
                        sinceMillis = sinceMillis,
                        lastUid = if (fullEmailRescan) 0L else account.lastUid,
                        lastUidValidity = if (fullEmailRescan) 0L else account.lastUidValidity
                    )
                }
                fetchResult.onSuccess { fetched ->
                    totalEmailHeaders += fetched.scannedHeaderCount
                    val parsedEmail = withContext(Dispatchers.Default) {
                        EmailFinanceParser.extractBatch(fetched.messages, zone)
                    }
                    emailBills += parsedEmail.bills
                    emailTxs += parsedEmail.transactions
                    emailRepayments += parsedEmail.repayments
                    dao.updateEmailSyncCursor(
                        id = account.id,
                        lastUid = maxOf(account.lastUid, fetched.maxUid),
                        lastUidValidity = fetched.uidValidity,
                        lastSyncAt = now,
                        status = "成功 · 扫描${fetched.scannedHeaderCount}封 / 解析${fetched.messages.size}封"
                    )
                }.onFailure { err ->
                    val errMsg = err.message?.take(60) ?: "连接失败"
                    dao.updateEmailSyncCursor(
                        id = account.id,
                        lastUid = account.lastUid,
                        lastUidValidity = account.lastUidValidity,
                        lastSyncAt = now,
                        status = "失败：$errMsg"
                    )
                    emailErrors += "${account.email}: $errMsg"
                }
            }
        }

        // 3. Preserve previously synced Email transactions on incremental sync so they aren't lost
        val previousEmailTxs = if (!fullEmailRescan) {
            dao.getAllTransactions()
                .filter { it.source == FinanceDataSource.EMAIL.code || it.source == FinanceDataSource.MERGED.code }
                .map { it.toParsedTx() }
        } else {
            emptyList()
        }

        // 4. Cross-source merge & 3-layer repayment reconciliation
        val merged = withContext(Dispatchers.Default) {
            FinanceCrossSourceMerger.mergeAndReconcile(
                smsBills = smsRaw.bills,
                smsTransactions = smsRaw.transactions,
                smsRepayments = smsRaw.repayments,
                emailBills = emailBills,
                emailTransactions = (previousEmailTxs + emailTxs),
                emailRepayments = emailRepayments,
                smsIncomingCredits = smsRaw.incomingCredits,
                zoneId = zone
            )
        }

        val blockedInstitutions = dao.getBlockedInstitutions().toHashSet()
        var autoReconciledPaid = 0
        val alarmIdsToDisable = mutableListOf<Long>()

        transactionRunner.runInTransaction {
            val existingByKey = dao.getAllBills().associateBy { it.dedupKey }

            val mergedEntities = merged.bills.map { item ->
                val existing = existingByKey[item.dedupKey]
                val wasPaid = existing?.isPaid == 1
                val nowPaid = wasPaid || item.isPaid
                val isDismissed = existing?.isDismissed == 1 || item.institution in blockedInstitutions
                if (!wasPaid && item.isPaid) {
                    autoReconciledPaid++
                    existing?.linkedAlarmId?.let { alarmIdsToDisable += it }
                }
                val finalPaidCents = maxOf(existing?.paidCents ?: 0L, item.paidCents)
                val finalPaidReason = when {
                    wasPaid && existing?.paidReason != null -> existing.paidReason
                    item.isPaid -> item.paidReason ?: "自动核销"
                    else -> existing?.paidReason
                }
                SmsBillEntity(
                    id = existing?.id ?: 0L,
                    dedupKey = item.dedupKey,
                    smsId = item.sourceId,
                    smsDate = item.sourceDate,
                    category = item.category.code,
                    institution = item.institution,
                    cardLast4 = item.cardLast4 ?: existing?.cardLast4,
                    amountCents = item.amountCents,
                    minPayCents = item.minPayCents ?: existing?.minPayCents,
                    dueDateEpochDay = item.dueDate?.toEpochDay() ?: existing?.dueDateEpochDay,
                    billMonth = item.billMonth,
                    isPaid = if (nowPaid) 1 else 0,
                    linkedAlarmId = if (isDismissed) null else existing?.linkedAlarmId,
                    rawSnippet = item.rawSnippet,
                    updatedAt = now,
                    currency = item.currency,
                    source = mergeSourceCode(existing?.source, item.source.code),
                    paidCents = finalPaidCents,
                    paidReason = finalPaidReason,
                    isDismissed = if (isDismissed) 1 else 0,
                    itemTitle = item.itemTitle ?: existing?.itemTitle,
                    reconcileTrail = item.reconcileTrail ?: existing?.reconcileTrail
                )
            }

            // Auto-clean previously stored Google OAuth non-billing notices
            existingByKey.values
                .filter { entity ->
                    entity.isDismissed == 0 &&
                        entity.rawSnippet.contains("shared some google account data", ignoreCase = true)
                }
                .forEach { noisy ->
                    noisy.linkedAlarmId?.let { alarmIdsToDisable += it }
                    dao.setBillDismissed(noisy.id, 1, now)
                }

            if (mergedEntities.isNotEmpty()) {
                dao.upsertBills(mergedEntities)
            }

            // Refresh auto-inferred credit card billing-day profiles (never overwrites manually calibrated profiles)
            val explicitStmtDays = merged.bills
                .filter { it.category == BillCategory.CREDIT_CARD && it.statementDay != null }
                .sortedByDescending { it.sourceDate }
                .associate { it.institution to it.statementDay!! }
            val allStoredBillsAfter = dao.getAllBills().map { it.toDomain() }
            val existingProfiles = dao.getCreditCardProfiles().map { it.toDomain() }
            val inferredProfiles = CreditCardCycleCalculator.inferProfilesFromBills(
                bills = allStoredBillsAfter,
                existingProfiles = existingProfiles,
                explicitStatementDaysByBank = explicitStmtDays,
                zoneId = zone,
                nowMillis = now
            )
            if (inferredProfiles.isNotEmpty()) {
                dao.upsertCreditCardProfiles(inferredProfiles.map { it.toEntity() })
            }

            dao.deleteAllTransactions()
            if (merged.transactions.isNotEmpty()) {
                dao.upsertTransactions(
                    merged.transactions.map { tx ->
                        SmsTransactionEntity(
                            dedupKey = tx.dedupKey,
                            smsId = tx.sourceId,
                            bankName = tx.bankName,
                            cardLast4 = tx.cardLast4,
                            amountCents = tx.amountCents,
                            txTime = tx.txTime,
                            txMonth = tx.txMonth,
                            txType = tx.txType.code,
                            summary = tx.summary,
                            currency = tx.currency,
                            source = tx.source.code,
                            merchant = tx.merchant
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
        }

        // 5. Auto-create "1 day before due date at 19:00" reminders for new upcoming unpaid bills
        val currentMeta = metaStore.meta.value
        var autoCreatedCount = 0
        if (currentMeta.autoCreateReminders) {
            val allStoredBills = dao.getAllBills().map { it.toDomain() }
            val candidatesForAutoReminder = allStoredBills.filter { bill ->
                !bill.isPaid &&
                    !bill.isDismissed &&
                    bill.institution !in blockedInstitutions &&
                    bill.linkedAlarmId == null &&
                    isEligibleForAutoReminder(bill, today, zone)
            }
            if (candidatesForAutoReminder.isNotEmpty()) {
                val res = createRemindersForBills(candidatesForAutoReminder)
                autoCreatedCount = res.createdCount
            }
        }

        if (alarmIdsToDisable.isNotEmpty() || autoCreatedCount > 0) {
            scheduleCloudSyncIfLoggedIn()
            WidgetUpdater.updateAll(context)
        }

        val summaryText = buildString {
            append("短信${smsRaw.scannedCount}条")
            if (totalEmailHeaders > 0) append(" · 邮件${totalEmailHeaders}封")
            if (autoCreatedCount > 0) append(" · 新建提醒${autoCreatedCount}条")
            if (autoReconciledPaid > 0) append(" · 核销已付${autoReconciledPaid}笔")
        }

        metaStore.update { prev ->
            prev.copy(
                lastScanAt = now,
                scannedSmsCount = smsRaw.scannedCount,
                scannedEmailCount = if (includeEmail) totalEmailHeaders else prev.scannedEmailCount,
                extractedBillCount = merged.bills.size,
                extractedTxCount = merged.transactions.size,
                scanWindowMonths = monthsBack,
                lastDailyRunAt = if (fromDailyWorker) now else prev.lastDailyRunAt,
                lastDailySummary = if (fromDailyWorker) summaryText else prev.lastDailySummary
            )
        }

        return SmsScanSummary(
            scannedSmsCount = smsRaw.scannedCount,
            scannedEmailCount = totalEmailHeaders,
            billCount = merged.bills.size,
            transactionCount = merged.transactions.size,
            autoReconciledPaidCount = autoReconciledPaid,
            autoCreatedReminderCount = autoCreatedCount,
            emailErrors = emailErrors
        )
    }

    /**
     * Only auto-creates reminders for genuinely upcoming due bills (>= today) or very recent urgent
     * arrears (<= 7 days old), so scanning 12 months of history never spams reminders for old overdue items.
     */
    private fun isEligibleForAutoReminder(
        bill: SmsBill,
        today: LocalDate,
        zone: ZoneId
    ): Boolean {
        val due = bill.dueDate
        if (due != null) {
            return !due.isBefore(today)
        }
        // Only auto-create immediate urgent reminders for utility/telecom low-balance/arrears SMS;
        // email renewals/memberships must have an explicit future due date to avoid noisy false alarms.
        if (bill.category == BillCategory.MEMBERSHIP || bill.category == BillCategory.DOMAIN_CLOUD) {
            return false
        }
        val receivedDate = Instant.ofEpochMilli(bill.smsDate).atZone(zone).toLocalDate()
        return !receivedDate.isBefore(today.minusDays(7))
    }

    /**
     * Creates (or re-enables) a "1 day before due date at 19:00" (or user-configured time) reminder.
     * Note: Never puts raw SMS/Email body into Alarm.note so cloud sync never receives raw content.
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

        val meta = metaStore.meta.value
        val userId = sessionStore.userIdFlow.first()
        val triggerMillis = BillReminderScheduleCalculator.computeReminderTimeMillis(
            dueDate = bill.dueDate,
            nowMillis = now,
            remindHour = meta.remindHour,
            remindMinute = meta.remindMinute
        )
        val alarm = buildAlarmForBill(bill, userId, triggerMillis, now, meta.remindHour, meta.remindMinute)
        val savedId = alarmRepository.save(alarm)
        alarmRepository.getById(savedId)?.let { alarmScheduler.schedule(it) }
        dao.updateLinkedAlarmId(bill.id, savedId, now)
        scheduleCloudSyncIfLoggedIn()
        WidgetUpdater.updateAll(context)
        return savedId
    }

    suspend fun createRemindersForBills(bills: List<SmsBill>): BatchReminderResult {
        var created = 0
        var skipped = 0
        val now = System.currentTimeMillis()
        val meta = metaStore.meta.value
        val userId = sessionStore.userIdFlow.first()

        for (bill in bills) {
            if (bill.isPaid || bill.isDismissed) {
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
                nowMillis = now,
                remindHour = meta.remindHour,
                remindMinute = meta.remindMinute
            )
            val alarm = buildAlarmForBill(bill, userId, triggerMillis, now, meta.remindHour, meta.remindMinute)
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
        dao.markBillPaid(
            billId = bill.id,
            isPaid = if (paid) 1 else 0,
            paidReason = if (paid) "手动标记" else null,
            updatedAt = now
        )
        if (paid && bill.linkedAlarmId != null) {
            disableLinkedAlarmIfPresent(bill.linkedAlarmId)
            scheduleCloudSyncIfLoggedIn()
            WidgetUpdater.updateAll(context)
        }
    }

    /**
     * Permanently dismisses a single bill/renewal item so future daily scans NEVER resurrect it,
     * and deletes/cancels its linked alarm if any.
     */
    suspend fun dismissBill(bill: SmsBill) {
        val now = System.currentTimeMillis()
        bill.linkedAlarmId?.let { alarmId ->
            deleteLinkedAlarmIfPresent(alarmId)
        }
        dao.setBillDismissed(bill.id, 1, now)
        if (bill.linkedAlarmId != null) {
            scheduleCloudSyncIfLoggedIn()
            WidgetUpdater.updateAll(context)
        }
    }

    suspend fun restoreDismissedBill(bill: SmsBill) {
        dao.setBillDismissed(bill.id, 0, System.currentTimeMillis())
    }

    suspend fun blockInstitution(institution: String) {
        val now = System.currentTimeMillis()
        val linkedBills = dao.getLinkedBillsByInstitution(institution)
        linkedBills.forEach { entity ->
            entity.linkedAlarmId?.let { deleteLinkedAlarmIfPresent(it) }
        }
        dao.addBlockedSource(FinanceBlockedSourceEntity(institution = institution, createdAt = now))
        dao.dismissBillsByInstitution(institution, now)
        if (linkedBills.isNotEmpty()) {
            scheduleCloudSyncIfLoggedIn()
            WidgetUpdater.updateAll(context)
        }
    }

    suspend fun unblockInstitution(institution: String) {
        dao.removeBlockedSource(institution)
    }

    private suspend fun disableLinkedAlarmIfPresent(alarmId: Long) {
        val existing = alarmRepository.getById(alarmId) ?: return
        if (existing.enabled && existing.status == 0) {
            alarmRepository.setEnabled(alarmId, false)
            alarmScheduler.cancel(alarmId)
        }
    }

    private suspend fun deleteLinkedAlarmIfPresent(alarmId: Long) {
        val existing = alarmRepository.getById(alarmId) ?: return
        if (existing.status == 0) {
            alarmScheduler.cancel(alarmId)
            alarmRepository.delete(alarmId)
        }
    }

    private suspend fun scheduleCloudSyncIfLoggedIn() {
        val userId = sessionStore.userIdFlow.first()
        if (userId > 0L) {
            syncScheduler.scheduleDebouncedSync()
        }
    }

    private fun mergeSourceCode(existing: String?, incoming: String): String = when {
        existing == null -> incoming
        existing == incoming -> existing
        else -> FinanceDataSource.MERGED.code
    }

    private fun buildAlarmForBill(
        bill: SmsBill,
        userId: Long,
        triggerMillis: Long,
        now: Long,
        remindHour: Int,
        remindMinute: Int
    ): Alarm {
        val verb = when (bill.category) {
            BillCategory.CREDIT_CARD, BillCategory.LOAN -> "还款"
            BillCategory.MEMBERSHIP, BillCategory.DOMAIN_CLOUD -> "续费"
            BillCategory.UTILITY, BillCategory.TELECOM -> "缴费"
        }
        val detailSuffix = when {
            !bill.itemTitle.isNullOrBlank() -> "·${bill.itemTitle}"
            !bill.cardLast4.isNullOrBlank() -> "尾号${bill.cardLast4}"
            else -> ""
        }
        val effectiveAmt = bill.effectiveDueCents
        val amountSuffix = if (effectiveAmt > 0L) "（${formatMoney(effectiveAmt, bill.currency)}）" else ""
        val title = "$verb：${bill.institution}$detailSuffix$amountSuffix"
        val timeText = String.format(java.util.Locale.US, "%02d:%02d", remindHour, remindMinute)

        val note = buildString {
            append("分类：").append(bill.category.label)
            append("\n机构/服务：").append(bill.displayTitle)
            append("\n账单月份：").append(bill.billMonth)
            append("\n到期日：").append(bill.dueDate?.toString() ?: "请尽快处理")
            if (effectiveAmt > 0L) {
                append("\n待付金额：").append(formatMoney(effectiveAmt, bill.currency))
            }
            if (bill.isPartiallyPaid) {
                append("\n已还金额：").append(formatMoney(bill.paidCents, bill.currency))
            }
            if (bill.minPayCents != null && bill.minPayCents > 0L) {
                append("\n最低还款：").append(formatMoney(bill.minPayCents, bill.currency))
            }
            append("\n来源：本地${bill.source.label}识别（提前1天 $timeText 提醒）")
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
    updatedAt = updatedAt,
    currency = currency,
    source = FinanceDataSource.fromCode(source),
    paidCents = paidCents,
    paidReason = paidReason,
    isDismissed = isDismissed == 1,
    itemTitle = itemTitle,
    reconcileTrail = reconcileTrail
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
    summary = summary,
    currency = currency,
    source = FinanceDataSource.fromCode(source),
    merchant = merchant
)

private fun SmsTransactionEntity.toParsedTx(): ParsedFinanceTx = ParsedFinanceTx(
    dedupKey = dedupKey,
    sourceId = smsId,
    bankName = bankName,
    cardLast4 = cardLast4,
    amountCents = amountCents,
    txTime = txTime,
    txMonth = txMonth,
    txType = SmsTxType.entries.firstOrNull { it.code == txType } ?: SmsTxType.SPEND,
    currency = currency,
    source = FinanceDataSource.fromCode(source),
    summary = summary,
    merchant = merchant
)

private fun EmailAccountEntity.toDomain(): EmailAccount = EmailAccount(
    id = id,
    email = email,
    provider = EmailProvider.fromCode(provider),
    imapHost = imapHost,
    imapPort = imapPort,
    enabled = enabled == 1,
    lastUid = lastUid,
    lastUidValidity = lastUidValidity,
    lastSyncAt = lastSyncAt,
    lastSyncStatus = lastSyncStatus,
    createdAt = createdAt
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

private fun CreditCardProfileEntity.toDomain(): CreditCardProfile = CreditCardProfile(
    bankName = bankName,
    cardLast4 = cardLast4,
    statementDay = statementDay,
    dueDay = dueDay,
    graceDays = graceDays,
    isManual = isManual == 1,
    hidden = hidden == 1,
    updatedAt = updatedAt
)

private fun CreditCardProfile.toEntity(): CreditCardProfileEntity = CreditCardProfileEntity(
    bankName = bankName,
    cardLast4 = cardLast4,
    statementDay = statementDay,
    dueDay = dueDay,
    graceDays = graceDays,
    isManual = if (isManual) 1 else 0,
    hidden = if (hidden) 1 else 0,
    updatedAt = updatedAt
)
