package com.smartclock.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sms_transactions",
    indices = [
        Index(value = ["dedupKey"], unique = true),
        Index(value = ["txType", "txMonth"]),
        Index(value = ["bankName", "txMonth"])
    ]
)
data class SmsTransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dedupKey: String,
    val smsId: Long,
    val bankName: String,
    val cardLast4: String?,
    val amountCents: Long,
    val txTime: Long,
    val txMonth: String,
    val txType: String,
    val summary: String,
    val currency: String = "CNY",
    val source: String = "SMS",
    val merchant: String? = null
)
