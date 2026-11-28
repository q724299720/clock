package com.smartclock.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "email_accounts",
    indices = [Index(value = ["email"], unique = true)]
)
data class EmailAccountEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val email: String,
    val provider: String,
    val imapHost: String,
    val imapPort: Int = 993,
    val encryptedPassword: String,
    val enabled: Int = 1,
    val lastUid: Long = 0L,
    val lastUidValidity: Long = 0L,
    val lastSyncAt: Long = 0L,
    val lastSyncStatus: String? = null,
    val createdAt: Long
)
