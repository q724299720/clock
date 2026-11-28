package com.smartclock.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SmsScanMeta(
    val lastScanAt: Long = 0L,
    val scannedSmsCount: Int = 0,
    val scannedEmailCount: Int = 0,
    val extractedBillCount: Int = 0,
    val extractedTxCount: Int = 0,
    val scanWindowMonths: Int = 12,
    val dailySyncEnabled: Boolean = true,
    val dailySyncHour: Int = 9,
    val dailySyncMinute: Int = 30,
    val autoCreateReminders: Boolean = true,
    val remindHour: Int = 19,
    val remindMinute: Int = 0,
    val lastDailyRunAt: Long = 0L,
    val lastDailySummary: String? = null,
    val monthlyBudgetCents: Long = 0L
)

class SmsFinanceMetaStore(context: Context) {
    private val prefs = context.getSharedPreferences("sms_finance_meta", Context.MODE_PRIVATE)

    private val _meta = MutableStateFlow(readMeta())
    val meta: StateFlow<SmsScanMeta> = _meta.asStateFlow()

    fun update(transform: (SmsScanMeta) -> SmsScanMeta) {
        val next = transform(_meta.value)
        save(next)
    }

    fun save(meta: SmsScanMeta) {
        prefs.edit()
            .putLong(KEY_LAST_SCAN_AT, meta.lastScanAt)
            .putInt(KEY_SCANNED_COUNT, meta.scannedSmsCount)
            .putInt(KEY_SCANNED_EMAIL_COUNT, meta.scannedEmailCount)
            .putInt(KEY_BILL_COUNT, meta.extractedBillCount)
            .putInt(KEY_TX_COUNT, meta.extractedTxCount)
            .putInt(KEY_WINDOW_MONTHS, meta.scanWindowMonths)
            .putBoolean(KEY_DAILY_SYNC_ENABLED, meta.dailySyncEnabled)
            .putInt(KEY_DAILY_SYNC_HOUR, meta.dailySyncHour)
            .putInt(KEY_DAILY_SYNC_MINUTE, meta.dailySyncMinute)
            .putBoolean(KEY_AUTO_CREATE_REMINDERS, meta.autoCreateReminders)
            .putInt(KEY_REMIND_HOUR, meta.remindHour)
            .putInt(KEY_REMIND_MINUTE, meta.remindMinute)
            .putLong(KEY_LAST_DAILY_RUN_AT, meta.lastDailyRunAt)
            .putString(KEY_LAST_DAILY_SUMMARY, meta.lastDailySummary)
            .putLong(KEY_MONTHLY_BUDGET_CENTS, meta.monthlyBudgetCents)
            .apply()
        _meta.value = meta
    }

    private fun readMeta(): SmsScanMeta = SmsScanMeta(
        lastScanAt = prefs.getLong(KEY_LAST_SCAN_AT, 0L),
        scannedSmsCount = prefs.getInt(KEY_SCANNED_COUNT, 0),
        scannedEmailCount = prefs.getInt(KEY_SCANNED_EMAIL_COUNT, 0),
        extractedBillCount = prefs.getInt(KEY_BILL_COUNT, 0),
        extractedTxCount = prefs.getInt(KEY_TX_COUNT, 0),
        scanWindowMonths = prefs.getInt(KEY_WINDOW_MONTHS, 12),
        dailySyncEnabled = prefs.getBoolean(KEY_DAILY_SYNC_ENABLED, true),
        dailySyncHour = prefs.getInt(KEY_DAILY_SYNC_HOUR, 9),
        dailySyncMinute = prefs.getInt(KEY_DAILY_SYNC_MINUTE, 30),
        autoCreateReminders = prefs.getBoolean(KEY_AUTO_CREATE_REMINDERS, true),
        remindHour = prefs.getInt(KEY_REMIND_HOUR, 19),
        remindMinute = prefs.getInt(KEY_REMIND_MINUTE, 0),
        lastDailyRunAt = prefs.getLong(KEY_LAST_DAILY_RUN_AT, 0L),
        lastDailySummary = prefs.getString(KEY_LAST_DAILY_SUMMARY, null),
        monthlyBudgetCents = prefs.getLong(KEY_MONTHLY_BUDGET_CENTS, 0L)
    )

    companion object {
        private const val KEY_LAST_SCAN_AT = "last_scan_at"
        private const val KEY_SCANNED_COUNT = "scanned_sms_count"
        private const val KEY_SCANNED_EMAIL_COUNT = "scanned_email_count"
        private const val KEY_BILL_COUNT = "extracted_bill_count"
        private const val KEY_TX_COUNT = "extracted_tx_count"
        private const val KEY_WINDOW_MONTHS = "scan_window_months"
        private const val KEY_DAILY_SYNC_ENABLED = "daily_sync_enabled"
        private const val KEY_DAILY_SYNC_HOUR = "daily_sync_hour"
        private const val KEY_DAILY_SYNC_MINUTE = "daily_sync_minute"
        private const val KEY_AUTO_CREATE_REMINDERS = "auto_create_reminders"
        private const val KEY_REMIND_HOUR = "remind_hour"
        private const val KEY_REMIND_MINUTE = "remind_minute"
        private const val KEY_LAST_DAILY_RUN_AT = "last_daily_run_at"
        private const val KEY_LAST_DAILY_SUMMARY = "last_daily_summary"
        private const val KEY_MONTHLY_BUDGET_CENTS = "monthly_budget_cents"
    }
}
