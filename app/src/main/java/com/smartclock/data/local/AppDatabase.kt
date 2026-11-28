package com.smartclock.data.local

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [
        AlarmEntity::class,
        AlarmLogEntity::class,
        AlarmOccurrenceEntity::class,
        DeletedAlarmEntity::class,
        SmsBillEntity::class,
        SmsTransactionEntity::class,
        EmailAccountEntity::class,
        FinanceBlockedSourceEntity::class,
        BankFeeTargetEntity::class,
        CreditCardProfileEntity::class
    ],
    version = 9,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun alarmDao(): AlarmDao
    abstract fun alarmLogDao(): AlarmLogDao
    abstract fun alarmOccurrenceDao(): AlarmOccurrenceDao
    abstract fun deletedAlarmDao(): DeletedAlarmDao
    abstract fun smsFinanceDao(): SmsFinanceDao

    companion object {
        const val NAME = "smartclock.db"
    }
}
