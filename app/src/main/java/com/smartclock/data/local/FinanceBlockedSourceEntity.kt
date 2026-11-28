package com.smartclock.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "finance_blocked_sources")
data class FinanceBlockedSourceEntity(
    @PrimaryKey val institution: String,
    val createdAt: Long
)
