package com.smartclock.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class MonthlySpendRow(
    val txMonth: String,
    val totalCents: Long,
    val txCount: Int
)

data class BankSpendRow(
    val bankName: String,
    val totalCents: Long,
    val txCount: Int
)

@Dao
interface SmsFinanceDao {

    @Query(
        """
        SELECT * FROM sms_bills
        ORDER BY isDismissed ASC,
            isPaid ASC,
            CASE WHEN dueDateEpochDay IS NULL THEN 0 ELSE 1 END ASC,
            dueDateEpochDay ASC,
            smsDate DESC
        """
    )
    fun observeAllBills(): Flow<List<SmsBillEntity>>

    @Query("SELECT * FROM sms_bills")
    suspend fun getAllBills(): List<SmsBillEntity>

    @Query("SELECT * FROM sms_bills WHERE id = :id LIMIT 1")
    suspend fun getBillById(id: Long): SmsBillEntity?

    @Query("SELECT * FROM sms_bills WHERE dedupKey = :dedupKey LIMIT 1")
    suspend fun getBillByDedupKey(dedupKey: String): SmsBillEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBill(bill: SmsBillEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBills(bills: List<SmsBillEntity>)

    @Query("UPDATE sms_bills SET linkedAlarmId = :alarmId, updatedAt = :updatedAt WHERE id = :billId")
    suspend fun updateLinkedAlarmId(billId: Long, alarmId: Long?, updatedAt: Long)

    @Query("UPDATE sms_bills SET linkedAlarmId = :newAlarmId WHERE linkedAlarmId = :oldAlarmId")
    suspend fun remapLinkedAlarmId(oldAlarmId: Long, newAlarmId: Long)

    @Query("UPDATE sms_bills SET isPaid = :isPaid, paidReason = :paidReason, updatedAt = :updatedAt WHERE id = :billId")
    suspend fun markBillPaid(billId: Long, isPaid: Int, paidReason: String?, updatedAt: Long)

    @Query("UPDATE sms_bills SET isDismissed = :isDismissed, linkedAlarmId = NULL, updatedAt = :updatedAt WHERE id = :billId")
    suspend fun setBillDismissed(billId: Long, isDismissed: Int, updatedAt: Long)

    @Query("UPDATE sms_bills SET isDismissed = 1, linkedAlarmId = NULL, updatedAt = :updatedAt WHERE institution = :institution")
    suspend fun dismissBillsByInstitution(institution: String, updatedAt: Long)

    @Query("SELECT * FROM sms_bills WHERE institution = :institution AND linkedAlarmId IS NOT NULL")
    suspend fun getLinkedBillsByInstitution(institution: String): List<SmsBillEntity>

    @Query("DELETE FROM sms_bills")
    suspend fun deleteAllBills()

    // --- Transactions (RMB spending analytics) ---

    @Query(
        """
        SELECT txMonth, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType = :txType AND currency = 'CNY'
        GROUP BY txMonth
        ORDER BY txMonth DESC
        """
    )
    fun observeMonthlyTotals(txType: String): Flow<List<MonthlySpendRow>>

    @Query(
        """
        SELECT bankName, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType = :txType AND txMonth = :txMonth AND currency = 'CNY'
        GROUP BY bankName
        ORDER BY totalCents DESC, txCount DESC
        """
    )
    fun observeBankTotalsForMonth(txType: String, txMonth: String): Flow<List<BankSpendRow>>

    @Query(
        """
        SELECT bankName, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType = :txType AND currency = 'CNY'
        GROUP BY bankName
        ORDER BY totalCents DESC, txCount DESC
        """
    )
    fun observeBankTotalsAll(txType: String): Flow<List<BankSpendRow>>

    @Query(
        """
        SELECT * FROM sms_transactions
        WHERE txType = :txType AND txMonth = :txMonth AND currency = 'CNY'
        ORDER BY txTime DESC
        """
    )
    fun observeTransactionsForMonth(txType: String, txMonth: String): Flow<List<SmsTransactionEntity>>

    @Query(
        """
        SELECT * FROM sms_transactions
        WHERE txType = :txType AND currency = 'CNY'
        ORDER BY txTime DESC
        """
    )
    fun observeAllTransactions(txType: String): Flow<List<SmsTransactionEntity>>

    @Query(
        """
        SELECT txMonth, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType IN (:txTypes) AND currency = 'CNY'
        GROUP BY txMonth
        ORDER BY txMonth DESC
        """
    )
    fun observeMonthlyTotalsByTypes(txTypes: List<String>): Flow<List<MonthlySpendRow>>

    @Query(
        """
        SELECT bankName, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType IN (:txTypes) AND txMonth = :txMonth AND currency = 'CNY'
        GROUP BY bankName
        ORDER BY totalCents DESC, txCount DESC
        """
    )
    fun observeBankTotalsForMonthByTypes(txTypes: List<String>, txMonth: String): Flow<List<BankSpendRow>>

    @Query(
        """
        SELECT bankName, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType IN (:txTypes) AND currency = 'CNY'
        GROUP BY bankName
        ORDER BY totalCents DESC, txCount DESC
        """
    )
    fun observeBankTotalsAllByTypes(txTypes: List<String>): Flow<List<BankSpendRow>>

    @Query(
        """
        SELECT * FROM sms_transactions
        WHERE txType IN (:txTypes) AND txMonth = :txMonth AND currency = 'CNY'
        ORDER BY txTime DESC
        """
    )
    fun observeTransactionsForMonthByTypes(txTypes: List<String>, txMonth: String): Flow<List<SmsTransactionEntity>>

    @Query(
        """
        SELECT * FROM sms_transactions
        WHERE txType IN (:txTypes) AND currency = 'CNY'
        ORDER BY txTime DESC
        """
    )
    fun observeAllTransactionsByTypes(txTypes: List<String>): Flow<List<SmsTransactionEntity>>

    @Query("SELECT * FROM sms_transactions")
    suspend fun getAllTransactions(): List<SmsTransactionEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransactions(transactions: List<SmsTransactionEntity>)

    @Query("DELETE FROM sms_transactions")
    suspend fun deleteAllTransactions()

    // --- Email Accounts ---

    @Query("SELECT * FROM email_accounts ORDER BY createdAt ASC")
    fun observeEmailAccounts(): Flow<List<EmailAccountEntity>>

    @Query("SELECT * FROM email_accounts WHERE enabled = 1 ORDER BY createdAt ASC")
    suspend fun getEnabledEmailAccounts(): List<EmailAccountEntity>

    @Query("SELECT * FROM email_accounts WHERE id = :id LIMIT 1")
    suspend fun getEmailAccountById(id: Long): EmailAccountEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertEmailAccount(account: EmailAccountEntity): Long

    @Query(
        """
        UPDATE email_accounts
        SET lastUid = :lastUid,
            lastUidValidity = :lastUidValidity,
            lastSyncAt = :lastSyncAt,
            lastSyncStatus = :status
        WHERE id = :id
        """
    )
    suspend fun updateEmailSyncCursor(
        id: Long,
        lastUid: Long,
        lastUidValidity: Long,
        lastSyncAt: Long,
        status: String
    )

    @Query("DELETE FROM email_accounts WHERE id = :id")
    suspend fun deleteEmailAccount(id: Long)

    // --- Blocked Institutions ---

    @Query("SELECT * FROM finance_blocked_sources ORDER BY createdAt DESC")
    fun observeBlockedSources(): Flow<List<FinanceBlockedSourceEntity>>

    @Query("SELECT institution FROM finance_blocked_sources")
    suspend fun getBlockedInstitutions(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun addBlockedSource(entity: FinanceBlockedSourceEntity)

    @Query("DELETE FROM finance_blocked_sources WHERE institution = :institution")
    suspend fun removeBlockedSource(institution: String)

    // --- Annual Fee Waiver Swipe Targets ---

    @Query("SELECT * FROM bank_fee_targets")
    fun observeBankFeeTargets(): Flow<List<BankFeeTargetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertBankFeeTarget(target: BankFeeTargetEntity)

    @Query("DELETE FROM bank_fee_targets WHERE bankName = :bankName")
    suspend fun deleteBankFeeTarget(bankName: String)

    // --- Yearly per-bank spend counts (for annual-fee waiver progress) ---

    @Query(
        """
        SELECT bankName, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType = 'SPEND' AND txMonth LIKE :yearPrefix AND currency = 'CNY'
        GROUP BY bankName
        ORDER BY txCount DESC, totalCents DESC
        """
    )
    fun observeBankTotalsForYear(yearPrefix: String): Flow<List<BankSpendRow>>

    // --- Credit Card Billing-Day Profiles ---

    @Query("SELECT * FROM credit_card_profiles ORDER BY bankName ASC")
    fun observeCreditCardProfiles(): Flow<List<CreditCardProfileEntity>>

    @Query("SELECT * FROM credit_card_profiles")
    suspend fun getCreditCardProfiles(): List<CreditCardProfileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCreditCardProfile(profile: CreditCardProfileEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCreditCardProfiles(profiles: List<CreditCardProfileEntity>)

    @Query("DELETE FROM credit_card_profiles WHERE bankName = :bankName")
    suspend fun deleteCreditCardProfile(bankName: String)
}
