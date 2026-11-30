package com.smartclock.domain.model

import java.time.LocalDate
import java.util.Locale

enum class BillCategory(val code: String, val label: String) {
    CREDIT_CARD("CREDIT_CARD", "信用卡"),
    LOAN("LOAN", "贷款/信用"),
    UTILITY("UTILITY", "水电燃气"),
    TELECOM("TELECOM", "话费宽带"),
    MEMBERSHIP("MEMBERSHIP", "会员/订阅"),
    DOMAIN_CLOUD("DOMAIN_CLOUD", "域名/云服务");

    companion object {
        fun fromCode(code: String): BillCategory = when (code) {
            "SUBSCRIPTION" -> DOMAIN_CLOUD
            else -> entries.firstOrNull { it.code == code } ?: CREDIT_CARD
        }
    }
}

enum class SmsTxType(val code: String, val label: String) {
    SPEND("SPEND", "信用卡逐笔"),
    DEBIT_SPEND("DEBIT_SPEND", "储蓄卡消费"),
    DEBIT_TRANSFER("DEBIT_TRANSFER", "储蓄卡转账"),
    BILL_SUMMARY("BILL_SUMMARY", "信用卡月账单");

    val isDebit: Boolean get() = this == DEBIT_SPEND || this == DEBIT_TRANSFER
}

enum class FinanceDataSource(val code: String, val label: String) {
    SMS("SMS", "短信"),
    EMAIL("EMAIL", "邮件"),
    MERGED("MERGED", "短信+邮件");

    companion object {
        fun fromCode(code: String): FinanceDataSource =
            entries.firstOrNull { it.code == code } ?: SMS
    }
}

enum class EmailProvider(
    val code: String,
    val label: String,
    val defaultHost: String,
    val defaultPort: Int,
    val authGuide: String
) {
    QQ(
        code = "QQ",
        label = "QQ 邮箱",
        defaultHost = "imap.qq.com",
        defaultPort = 993,
        authGuide = "在 QQ 邮箱网页版 → 设置 → 账户 → 开启 IMAP/SMTP 服务，生成 16 位授权码填入下方。"
    ),
    NETEASE_163(
        code = "NETEASE_163",
        label = "网易 163 邮箱",
        defaultHost = "imap.163.com",
        defaultPort = 993,
        authGuide = "在 163 邮箱网页版 → 设置 → POP3/SMTP/IMAP 中开启 IMAP 服务并获取授权码。"
    ),
    NETEASE_126(
        code = "NETEASE_126",
        label = "网易 126 邮箱",
        defaultHost = "imap.126.com",
        defaultPort = 993,
        authGuide = "在 126 邮箱网页版开启 IMAP 服务并获取客户端授权码。"
    ),
    OUTLOOK(
        code = "OUTLOOK",
        label = "Outlook / Hotmail",
        defaultHost = "outlook.office365.com",
        defaultPort = 993,
        authGuide = "使用微软账户应用专用密码连接 IMAP SSL（993）。"
    ),
    GMAIL(
        code = "GMAIL",
        label = "Gmail",
        defaultHost = "imap.gmail.com",
        defaultPort = 993,
        authGuide = "在 Google 账号开启两步验证并生成 16 位应用专用密码。"
    ),
    CUSTOM(
        code = "CUSTOM",
        label = "自定义 IMAP",
        defaultHost = "",
        defaultPort = 993,
        authGuide = "填写邮箱服务商提供的 IMAP SSL 主机地址、端口与授权码。"
    );

    companion object {
        fun fromCode(code: String): EmailProvider =
            entries.firstOrNull { it.code == code } ?: QQ

        fun detectFromEmail(email: String): EmailProvider {
            val domain = email.substringAfter('@', "").lowercase(Locale.US)
            return when {
                domain == "qq.com" || domain == "foxmail.com" -> QQ
                domain == "163.com" -> NETEASE_163
                domain == "126.com" -> NETEASE_126
                domain.contains("outlook") || domain.contains("hotmail") || domain.contains("live.com") -> OUTLOOK
                domain == "gmail.com" || domain == "googlemail.com" -> GMAIL
                else -> CUSTOM
            }
        }
    }
}

data class EmailAccount(
    val id: Long = 0L,
    val email: String,
    val provider: EmailProvider,
    val imapHost: String,
    val imapPort: Int = 993,
    val enabled: Boolean = true,
    val lastUid: Long = 0L,
    val lastUidValidity: Long = 0L,
    val lastSyncAt: Long = 0L,
    val lastSyncStatus: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)

data class SmsBill(
    val id: Long = 0L,
    val dedupKey: String,
    val smsId: Long,
    val smsDate: Long,
    val category: BillCategory,
    val institution: String,
    val cardLast4: String?,
    val amountCents: Long,
    val minPayCents: Long?,
    val dueDate: LocalDate?,
    val billMonth: String,
    val isPaid: Boolean,
    val linkedAlarmId: Long?,
    val rawSnippet: String,
    val updatedAt: Long,
    val currency: String = "CNY",
    val source: FinanceDataSource = FinanceDataSource.SMS,
    val paidCents: Long = 0L,
    val paidReason: String? = null,
    val isDismissed: Boolean = false,
    val itemTitle: String? = null,
    val reconcileTrail: String? = null
) {
    val remainingCents: Long
        get() = if (isPaid) 0L else (amountCents - paidCents).coerceAtLeast(0L)

    val isPartiallyPaid: Boolean
        get() = !isPaid && paidCents > 0L && amountCents > 0L && paidCents < amountCents

    val effectiveDueCents: Long
        get() = if (isPartiallyPaid) remainingCents else amountCents

    val displayTitle: String
        get() = buildString {
            append(institution)
            if (!itemTitle.isNullOrBlank() && !institution.equals(itemTitle, ignoreCase = true)) {
                append(" · ")
                append(itemTitle)
            } else if (!cardLast4.isNullOrBlank()) {
                append(" · ")
                append(cardLast4)
            }
        }
}

data class SmsTransaction(
    val id: Long = 0L,
    val dedupKey: String,
    val smsId: Long,
    val bankName: String,
    val cardLast4: String?,
    val amountCents: Long,
    val txTime: Long,
    val txMonth: String,
    val txType: SmsTxType,
    val summary: String,
    val currency: String = "CNY",
    val source: FinanceDataSource = FinanceDataSource.SMS,
    val merchant: String? = null
)

data class BankSpendSummary(
    val bankName: String,
    val totalCents: Long,
    val txCount: Int
)

data class MonthlySpendSummary(
    val txMonth: String,
    val totalCents: Long,
    val txCount: Int
)

fun formatMoney(amountCents: Long, currency: String = "CNY"): String {
    val negative = amountCents < 0
    val abs = kotlin.math.abs(amountCents)
    val major = abs / 100
    val minor = abs % 100
    val formatted = String.format(Locale.US, "%,d.%02d", major, minor)
    val prefix = when (currency.uppercase(Locale.US)) {
        "CNY", "RMB" -> "¥"
        "USD" -> "$"
        "EUR" -> "€"
        "GBP" -> "£"
        "HKD" -> "HK$"
        "JPY" -> "JPY "
        else -> "${currency.uppercase(Locale.US)} "
    }
    return if (negative) "-$prefix$formatted" else "$prefix$formatted"
}

fun formatYuan(amountCents: Long): String = formatMoney(amountCents, "CNY")

fun formatYuanPlain(amountCents: Long): String {
    val abs = kotlin.math.abs(amountCents)
    val yuan = abs / 100
    val cents = abs % 100
    return String.format(Locale.US, "%d.%02d", yuan, cents)
}

/**
 * Approximate reference conversion to CNY cents for fixed subscription / domain annual cost overview.
 */
fun approximateCnyCents(amountCents: Long, currency: String = "CNY"): Long {
    val rate = when (currency.uppercase(Locale.US)) {
        "CNY", "RMB" -> 1.0
        "USD" -> 7.25
        "EUR" -> 7.85
        "GBP" -> 9.20
        "HKD" -> 0.93
        "JPY" -> 0.048
        else -> 1.0
    }
    return kotlin.math.round(amountCents * rate).toLong()
}
