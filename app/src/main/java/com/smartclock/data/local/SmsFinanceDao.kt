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
        ORDER BY isPaid ASC,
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

    @Query("UPDATE sms_bills SET isPaid = :isPaid, updatedAt = :updatedAt WHERE id = :billId")
    suspend fun markBillPaid(billId: Long, isPaid: Int, updatedAt: Long)

    @Query("DELETE FROM sms_bills")
    suspend fun deleteAllBills()

    @Query(
        """
        SELECT txMonth, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType = :txType
        GROUP BY txMonth
        ORDER BY txMonth DESC
        """
    )
    fun observeMonthlyTotals(txType: String): Flow<List<MonthlySpendRow>>

    @Query(
        """
        SELECT bankName, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType = :txType AND txMonth = :txMonth
        GROUP BY bankName
        ORDER BY totalCents DESC, txCount DESC
        """
    )
    fun observeBankTotalsForMonth(txType: String, txMonth: String): Flow<List<BankSpendRow>>

    @Query(
        """
        SELECT bankName, SUM(amountCents) AS totalCents, COUNT(*) AS txCount
        FROM sms_transactions
        WHERE txType = :txType
        GROUP BY bankName
        ORDER BY totalCents DESC, txCount DESC
        """
    )
    fun observeBankTotalsAll(txType: String): Flow<List<BankSpendRow>>

    @Query(
        """
        SELECT * FROM sms_transactions
        WHERE txType = :txType AND txMonth = :txMonth
        ORDER BY txTime DESC
        """
    )
    fun observeTransactionsForMonth(txType: String, txMonth: String): Flow<List<SmsTransactionEntity>>

    @Query(
        """
        SELECT * FROM sms_transactions
        WHERE txType = :txType
        ORDER BY txTime DESC
        """
    )
    fun observeAllTransactions(txType: String): Flow<List<SmsTransactionEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTransactions(transactions: List<SmsTransactionEntity>)

    @Query("DELETE FROM sms_transactions")
    suspend fun deleteAllTransactions()
}
