package com.smartclock.data.local

import com.smartclock.domain.model.EmailProvider
import com.smartclock.util.EmailFinanceParser
import com.smartclock.util.RawEmailMessage
import com.sun.mail.imap.IMAPFolder
import com.sun.mail.imap.IMAPMessage
import com.sun.mail.imap.IMAPStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Date
import java.util.Properties
import javax.inject.Inject
import javax.inject.Singleton
import javax.mail.Address
import javax.mail.FetchProfile
import javax.mail.Folder
import javax.mail.Message
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.UIDFolder
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeUtility

data class EmailFetchResult(
    val messages: List<RawEmailMessage>,
    val scannedHeaderCount: Int,
    val maxUid: Long,
    val uidValidity: Long
)

@Singleton
class ImapEmailClient @Inject constructor() {

    suspend fun testConnection(
        email: String,
        host: String,
        port: Int,
        password: String,
        provider: EmailProvider
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val store = connectStore(email, host, port, password, provider)
            try {
                val inbox = store.getFolder("INBOX")
                inbox.open(Folder.READ_ONLY)
                try {
                    inbox.messageCount
                } finally {
                    inbox.close(false)
                }
            } finally {
                store.close()
            }
        }
    }

    /**
     * Read-only, peek-enabled incremental IMAP fetch.
     * - Never modifies SEEN/UNREAD flags in the user's mailbox.
     * - Bulk-fetches lightweight ENVELOPE headers first and only downloads bodies for
     *   billing/statement/renewal/subscription candidates.
     */
    suspend fun fetchCandidateEmails(
        email: String,
        host: String,
        port: Int,
        password: String,
        provider: EmailProvider,
        sinceMillis: Long,
        lastUid: Long = 0L,
        lastUidValidity: Long = 0L,
        maxHeadersPerSync: Int = 1000,
        maxCandidateBodies: Int = 220
    ): EmailFetchResult = withContext(Dispatchers.IO) {
        val store = connectStore(email, host, port, password, provider)
        try {
            val folder = store.getFolder("INBOX") as IMAPFolder
            folder.open(Folder.READ_ONLY)
            try {
                val uidValidity = folder.uidValidity
                val totalCount = folder.messageCount
                if (totalCount <= 0) {
                    return@withContext EmailFetchResult(emptyList(), 0, lastUid, uidValidity)
                }

                val messages: Array<Message> = if (lastUid > 0L && lastUidValidity == uidValidity) {
                    folder.getMessagesByUID(lastUid + 1L, UIDFolder.LASTUID)
                } else {
                    val startSeq = (totalCount - maxHeadersPerSync + 1).coerceAtLeast(1)
                    folder.getMessages(startSeq, totalCount)
                }

                if (messages.isEmpty()) {
                    return@withContext EmailFetchResult(emptyList(), 0, lastUid, uidValidity)
                }

                val fp = FetchProfile().apply {
                    add(FetchProfile.Item.ENVELOPE)
                    add(UIDFolder.FetchProfileItem.UID)
                }
                folder.fetch(messages, fp)

                var maxUid = lastUid
                val candidates = ArrayList<Pair<Long, Message>>()

                for (msg in messages) {
                    val uid = runCatching { folder.getUID(msg) }.getOrDefault(0L)
                    if (uid > maxUid) maxUid = uid

                    val receivedAt = (msg.receivedDate ?: msg.sentDate)?.time ?: continue
                    if (sinceMillis > 0L && receivedAt < sinceMillis) continue

                    val fromAddr = extractFromAddress(msg.from)
                    val fromName = extractFromName(msg.from)
                    val subject = decodeHeader(msg.subject)

                    if (EmailFinanceParser.isCandidateHeader(fromAddr, fromName, subject)) {
                        candidates.add(uid to msg)
                    }
                }

                val selected = if (candidates.size > maxCandidateBodies) {
                    candidates.takeLast(maxCandidateBodies)
                } else {
                    candidates
                }

                val parsedEmails = ArrayList<RawEmailMessage>(selected.size)
                for ((uid, msg) in selected) {
                    runCatching {
                        (msg as? IMAPMessage)?.peek = true
                        val receivedAt = (msg.receivedDate ?: msg.sentDate ?: Date()).time
                        val fromAddr = extractFromAddress(msg.from)
                        val fromName = extractFromName(msg.from)
                        val subject = decodeHeader(msg.subject)
                        val (htmlBody, textBody) = extractBodies(msg)
                        parsedEmails.add(
                            RawEmailMessage(
                                uid = uid,
                                fromAddress = fromAddr,
                                fromName = fromName,
                                subject = subject,
                                htmlBody = htmlBody,
                                textBody = textBody,
                                dateMillis = receivedAt
                            )
                        )
                    }
                }

                EmailFetchResult(
                    messages = parsedEmails,
                    scannedHeaderCount = messages.size,
                    maxUid = maxUid,
                    uidValidity = uidValidity
                )
            } finally {
                if (folder.isOpen) {
                    runCatching { folder.close(false) }
                }
            }
        } finally {
            runCatching { store.close() }
        }
    }

    private fun connectStore(
        email: String,
        host: String,
        port: Int,
        password: String,
        provider: EmailProvider
    ): IMAPStore {
        val props = Properties().apply {
            put("mail.store.protocol", "imaps")
            put("mail.imaps.host", host)
            put("mail.imaps.port", port.toString())
            put("mail.imaps.ssl.enable", "true")
            put("mail.imaps.ssl.protocols", "TLSv1.2 TLSv1.3")
            put("mail.imaps.connectiontimeout", "12000")
            put("mail.imaps.timeout", "20000")
            put("mail.imaps.writetimeout", "12000")
            put("mail.imaps.peek", "true")
            put("mail.imaps.fetchsize", "1048576")
        }
        val session = Session.getInstance(props)
        val store = session.getStore("imaps") as IMAPStore
        store.connect(host, port, email, password)
        if (provider == EmailProvider.NETEASE_163 || provider == EmailProvider.NETEASE_126 ||
            host.contains("163.com", ignoreCase = true) || host.contains("126.com", ignoreCase = true)
        ) {
            runCatching {
                store.id(
                    mapOf(
                        "name" to "SmartClock",
                        "version" to "1.0.0",
                        "vendor" to "SmartClock"
                    )
                )
            }
        }
        return store
    }

    private fun extractFromAddress(addresses: Array<Address>?): String {
        val first = addresses?.firstOrNull() as? InternetAddress ?: return addresses?.firstOrNull()?.toString().orEmpty()
        return first.address.orEmpty().trim()
    }

    private fun extractFromName(addresses: Array<Address>?): String {
        val first = addresses?.firstOrNull() as? InternetAddress ?: return ""
        return decodeHeader(first.personal)
    }

    private fun decodeHeader(raw: String?): String {
        if (raw.isNullOrBlank()) return ""
        return runCatching { MimeUtility.decodeText(raw) }.getOrDefault(raw).trim()
    }

    private fun extractBodies(part: Part): Pair<String?, String?> {
        var html: String? = null
        var text: String? = null

        fun walk(p: Part, depth: Int) {
            if (depth > 5) return
            val content = runCatching { p.content }.getOrNull() ?: return
            when {
                p.isMimeType("text/html") && html == null -> {
                    if (content is String) html = content
                }
                p.isMimeType("text/plain") && text == null -> {
                    if (content is String) text = content
                }
                content is Multipart -> {
                    for (i in 0 until content.count) {
                        val bodyPart = runCatching { content.getBodyPart(i) }.getOrNull() ?: continue
                        if (Part.ATTACHMENT.equals(bodyPart.disposition, ignoreCase = true)) continue
                        walk(bodyPart, depth + 1)
                    }
                }
            }
        }

        walk(part, 0)
        return html to text
    }
}
