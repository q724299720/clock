package com.smartclock.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "sms_bills",
    indices = [
        Index(value = ["dedupKey"], unique = true),
        Index(value = ["isPaid", "dueDateEpochDay"])
    ]
)
data class SmsBillEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val dedupKey: String,
    val smsId: Long,
    val smsDate: Long,
    val category: String,
    val institution: String,
    val cardLast4: String?,
    val amountCents: Long,
    val minPayCents: Long?,
    val dueDateEpochDay: Long?,
    val billMonth: String,
    val isPaid: Int = 0,
    val linkedAlarmId: Long? = null,
    val rawSnippet: String,
    val updatedAt: Long,
    val currency: String = "CNY",
    val source: String = "SMS",
    val paidCents: Long = 0L,
    val paidReason: String? = null,
    val isDismissed: Int = 0,
    val itemTitle: String? = null,
    val reconcileTrail: String? = null
)
