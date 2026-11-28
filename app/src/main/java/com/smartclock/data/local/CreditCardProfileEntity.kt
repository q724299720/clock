package com.smartclock.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "credit_card_profiles")
data class CreditCardProfileEntity(
    @PrimaryKey val bankName: String,
    val cardLast4: String? = null,
    val statementDay: Int,
    val dueDay: Int? = null,
    val graceDays: Int? = null,
    val isManual: Int = 0,
    val hidden: Int = 0,
    val updatedAt: Long = 0L
)
