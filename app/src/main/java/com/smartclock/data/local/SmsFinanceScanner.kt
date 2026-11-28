package com.smartclock.data.local

import android.content.Context
import android.provider.Telephony
import com.smartclock.util.RawSmsMessage
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmsFinanceScanner @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /**
     * Reads SMS inbox strictly locally on-device. Raw messages are never uploaded.
     *
     * @param sinceMillis epoch millis lower bound (0L reads full inbox history).
     */
    suspend fun readInboxMessages(sinceMillis: Long): List<RawSmsMessage> = withContext(Dispatchers.IO) {
        val result = ArrayList<RawSmsMessage>(512)
        val projection = arrayOf(
            Telephony.Sms._ID,
            Telephony.Sms.ADDRESS,
            Telephony.Sms.BODY,
            Telephony.Sms.DATE
        )
        val selection = if (sinceMillis > 0L) "${Telephony.Sms.DATE} >= ?" else null
        val selectionArgs = if (sinceMillis > 0L) arrayOf(sinceMillis.toString()) else null

        context.contentResolver.query(
            Telephony.Sms.Inbox.CONTENT_URI,
            projection,
            selection,
            selectionArgs,
            "${Telephony.Sms.DATE} ASC"
        )?.use { cursor ->
            val idCol = cursor.getColumnIndex(Telephony.Sms._ID)
            val addrCol = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
            val bodyCol = cursor.getColumnIndex(Telephony.Sms.BODY)
            val dateCol = cursor.getColumnIndex(Telephony.Sms.DATE)

            while (cursor.moveToNext()) {
                val id = if (idCol >= 0) cursor.getLong(idCol) else 0L
                val address = if (addrCol >= 0) cursor.getString(addrCol).orEmpty() else ""
                val body = if (bodyCol >= 0) cursor.getString(bodyCol).orEmpty() else ""
                val date = if (dateCol >= 0) cursor.getLong(dateCol) else 0L
                if (body.isNotBlank() && date > 0L) {
                    result.add(
                        RawSmsMessage(
                            id = id,
                            address = address,
                            body = body,
                            dateMillis = date
                        )
                    )
                }
            }
        }
        result
    }
}
