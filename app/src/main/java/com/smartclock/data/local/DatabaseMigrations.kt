package com.smartclock.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

object DatabaseMigrations {

    val MIGRATION_1_2 = object : Migration(1, 2) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS alarm_logs (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    alarmId INTEGER NOT NULL,
                    userId INTEGER NOT NULL,
                    firedAt INTEGER NOT NULL,
                    action INTEGER NOT NULL,
                    deviceId TEXT
                )
                """.trimIndent()
            )
        }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE alarms ADD COLUMN scheduleMode INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE alarms ADD COLUMN alertPolicy INTEGER")
            db.execSQL("ALTER TABLE alarms ADD COLUMN timeAnchorMode INTEGER")
            db.execSQL("ALTER TABLE alarms ADD COLUMN intervalMonths INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE alarms ADD COLUMN intervalYears INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE alarms ADD COLUMN templateId TEXT")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS alarm_occurrences (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    alarmId INTEGER NOT NULL,
                    triggerAt INTEGER NOT NULL,
                    originTriggerAt INTEGER NOT NULL,
                    source INTEGER NOT NULL,
                    status INTEGER NOT NULL,
                    snoozeCount INTEGER NOT NULL,
                    snoozeMinutes INTEGER NOT NULL,
                    expiresAt INTEGER,
                    createdAt INTEGER NOT NULL,
                    updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_alarm_occurrences_alarmId
                ON alarm_occurrences(alarmId)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_alarm_occurrences_status_triggerAt
                ON alarm_occurrences(status, triggerAt)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_alarm_occurrences_alarmId_source_status
                ON alarm_occurrences(alarmId, source, status)
                """.trimIndent()
            )
        }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE alarms ADD COLUMN clientUuid TEXT NOT NULL DEFAULT ''")
            db.execSQL("UPDATE alarms SET clientUuid = 'legacy-' || ABS(id) || '-' || createdAt WHERE clientUuid = ''")
            db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_alarms_clientUuid ON alarms(clientUuid)")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS alarm_logs_new (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    alarmId INTEGER NOT NULL,
                    userId INTEGER NOT NULL,
                    firedAt INTEGER NOT NULL,
                    action INTEGER NOT NULL,
                    deviceId TEXT,
                    logHash TEXT NOT NULL,
                    syncStatus INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                INSERT INTO alarm_logs_new (id, alarmId, userId, firedAt, action, deviceId, logHash, syncStatus)
                SELECT id, alarmId, userId, firedAt, action, deviceId, 'legacy-' || id, 1
                FROM alarm_logs
                """.trimIndent()
            )
            db.execSQL("DROP TABLE alarm_logs")
            db.execSQL("ALTER TABLE alarm_logs_new RENAME TO alarm_logs")
        }
    }

    val MIGRATION_4_5 = object : Migration(4, 5) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE alarms ADD COLUMN nextOverrideMode INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE alarms ADD COLUMN nextOverrideAnchorDate TEXT")
            db.execSQL("ALTER TABLE alarms ADD COLUMN nextOverrideAnchorTriggerAt INTEGER")
            db.execSQL("ALTER TABLE alarms ADD COLUMN nextOverrideTriggerAt INTEGER")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS deleted_alarms (
                    trashId INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    userId INTEGER NOT NULL,
                    alarmId INTEGER NOT NULL,
                    clientUuid TEXT NOT NULL,
                    title TEXT NOT NULL,
                    triggerTime INTEGER,
                    deletedAt INTEGER NOT NULL,
                    expiresAt INTEGER NOT NULL,
                    payloadJson TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_deleted_alarms_userId_deletedAt
                ON deleted_alarms(userId, deletedAt)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_deleted_alarms_clientUuid
                ON deleted_alarms(clientUuid)
                """.trimIndent()
            )
        }
    }

    val MIGRATION_5_6 = object : Migration(5, 6) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS sms_bills (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    dedupKey TEXT NOT NULL,
                    smsId INTEGER NOT NULL,
                    smsDate INTEGER NOT NULL,
                    category TEXT NOT NULL,
                    institution TEXT NOT NULL,
                    cardLast4 TEXT,
                    amountCents INTEGER NOT NULL,
                    minPayCents INTEGER,
                    dueDateEpochDay INTEGER,
                    billMonth TEXT NOT NULL,
                    isPaid INTEGER NOT NULL,
                    linkedAlarmId INTEGER,
                    rawSnippet TEXT NOT NULL,
                    updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS index_sms_bills_dedupKey
                ON sms_bills(dedupKey)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_sms_bills_isPaid_dueDateEpochDay
                ON sms_bills(isPaid, dueDateEpochDay)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS sms_transactions (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    dedupKey TEXT NOT NULL,
                    smsId INTEGER NOT NULL,
                    bankName TEXT NOT NULL,
                    cardLast4 TEXT,
                    amountCents INTEGER NOT NULL,
                    txTime INTEGER NOT NULL,
                    txMonth TEXT NOT NULL,
                    txType TEXT NOT NULL,
                    summary TEXT NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS index_sms_transactions_dedupKey
                ON sms_transactions(dedupKey)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_sms_transactions_txType_txMonth
                ON sms_transactions(txType, txMonth)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE INDEX IF NOT EXISTS index_sms_transactions_bankName_txMonth
                ON sms_transactions(bankName, txMonth)
                """.trimIndent()
            )
        }
    }

    val MIGRATION_6_7 = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sms_bills ADD COLUMN currency TEXT NOT NULL DEFAULT 'CNY'")
            db.execSQL("ALTER TABLE sms_bills ADD COLUMN source TEXT NOT NULL DEFAULT 'SMS'")
            db.execSQL("ALTER TABLE sms_bills ADD COLUMN paidCents INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE sms_bills ADD COLUMN paidReason TEXT")
            db.execSQL("ALTER TABLE sms_bills ADD COLUMN isDismissed INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE sms_bills ADD COLUMN itemTitle TEXT")

            db.execSQL("ALTER TABLE sms_transactions ADD COLUMN currency TEXT NOT NULL DEFAULT 'CNY'")
            db.execSQL("ALTER TABLE sms_transactions ADD COLUMN source TEXT NOT NULL DEFAULT 'SMS'")
            db.execSQL("ALTER TABLE sms_transactions ADD COLUMN merchant TEXT")

            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS email_accounts (
                    id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                    email TEXT NOT NULL,
                    provider TEXT NOT NULL,
                    imapHost TEXT NOT NULL,
                    imapPort INTEGER NOT NULL,
                    encryptedPassword TEXT NOT NULL,
                    enabled INTEGER NOT NULL,
                    lastUid INTEGER NOT NULL,
                    lastUidValidity INTEGER NOT NULL,
                    lastSyncAt INTEGER NOT NULL,
                    lastSyncStatus TEXT,
                    createdAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE UNIQUE INDEX IF NOT EXISTS index_email_accounts_email
                ON email_accounts(email)
                """.trimIndent()
            )
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS finance_blocked_sources (
                    institution TEXT PRIMARY KEY NOT NULL,
                    createdAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    val MIGRATION_7_8 = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL("ALTER TABLE sms_bills ADD COLUMN reconcileTrail TEXT")
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS bank_fee_targets (
                    bankName TEXT PRIMARY KEY NOT NULL,
                    annualTargetSwipes INTEGER NOT NULL,
                    updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }

    val MIGRATION_8_9 = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                """
                CREATE TABLE IF NOT EXISTS credit_card_profiles (
                    bankName TEXT PRIMARY KEY NOT NULL,
                    cardLast4 TEXT,
                    statementDay INTEGER NOT NULL,
                    dueDay INTEGER,
                    graceDays INTEGER,
                    isManual INTEGER NOT NULL,
                    hidden INTEGER NOT NULL,
                    updatedAt INTEGER NOT NULL
                )
                """.trimIndent()
            )
        }
    }
}
