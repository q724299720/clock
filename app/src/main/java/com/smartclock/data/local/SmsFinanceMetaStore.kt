package com.smartclock.data.local

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SmsScanMeta(
    val lastScanAt: Long = 0L,
    val scannedSmsCount: Int = 0,
    val extractedBillCount: Int = 0,
    val extractedTxCount: Int = 0,
    val scanWindowMonths: Int = 12
)

class SmsFinanceMetaStore(context: Context) {
    private val prefs = context.getSharedPreferences("sms_finance_meta", Context.MODE_PRIVATE)

    private val _meta = MutableStateFlow(readMeta())
    val meta: StateFlow<SmsScanMeta> = _meta.asStateFlow()

    fun save(meta: SmsScanMeta) {
        prefs.edit()
            .putLong(KEY_LAST_SCAN_AT, meta.lastScanAt)
            .putInt(KEY_SCANNED_COUNT, meta.scannedSmsCount)
            .putInt(KEY_BILL_COUNT, meta.extractedBillCount)
            .putInt(KEY_TX_COUNT, meta.extractedTxCount)
            .putInt(KEY_WINDOW_MONTHS, meta.scanWindowMonths)
            .apply()
        _meta.value = meta
    }

    private fun readMeta(): SmsScanMeta = SmsScanMeta(
        lastScanAt = prefs.getLong(KEY_LAST_SCAN_AT, 0L),
        scannedSmsCount = prefs.getInt(KEY_SCANNED_COUNT, 0),
        extractedBillCount = prefs.getInt(KEY_BILL_COUNT, 0),
        extractedTxCount = prefs.getInt(KEY_TX_COUNT, 0),
        scanWindowMonths = prefs.getInt(KEY_WINDOW_MONTHS, 12)
    )

    companion object {
        private const val KEY_LAST_SCAN_AT = "last_scan_at"
        private const val KEY_SCANNED_COUNT = "scanned_sms_count"
        private const val KEY_BILL_COUNT = "extracted_bill_count"
        private const val KEY_TX_COUNT = "extracted_tx_count"
        private const val KEY_WINDOW_MONTHS = "scan_window_months"
    }
}
