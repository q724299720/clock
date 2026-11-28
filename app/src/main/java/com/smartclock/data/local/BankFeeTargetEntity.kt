package com.smartclock.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "bank_fee_targets")
data class BankFeeTargetEntity(
    @PrimaryKey val bankName: String,
    val annualTargetSwipes: Int,
    val updatedAt: Long
)
