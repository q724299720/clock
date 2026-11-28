package com.smartclock.domain.model

import java.time.LocalDate
import java.util.Locale

enum class BillCategory(val code: String, val label: String) {
    CREDIT_CARD("CREDIT_CARD", "信用卡"),
    LOAN("LOAN", "贷款/信用"),
    UTILITY("UTILITY", "水电燃气"),
    TELECOM("TELECOM", "话费宽带"),
    SUBSCRIPTION("SUBSCRIPTION", "续费/服务");

    companion object {
        fun fromCode(code: String): BillCategory =
            entries.firstOrNull { it.code == code } ?: CREDIT_CARD
    }
}

enum class SmsTxType(val code: String, val label: String) {
    SPEND("SPEND", "逐笔消费"),
    BILL_SUMMARY("BILL_SUMMARY", "月度账单")
}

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
    val updatedAt: Long
) {
    val displayTitle: String
        get() = buildString {
            append(institution)
            if (!cardLast4.isNullOrBlank()) {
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
    val summary: String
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

fun formatYuan(amountCents: Long): String {
    val negative = amountCents < 0
    val abs = kotlin.math.abs(amountCents)
    val yuan = abs / 100
    val cents = abs % 100
    val formatted = String.format(Locale.US, "%,d.%02d", yuan, cents)
    return if (negative) "-¥$formatted" else "¥$formatted"
}

fun formatYuanPlain(amountCents: Long): String {
    val abs = kotlin.math.abs(amountCents)
    val yuan = abs / 100
    val cents = abs % 100
    return String.format(Locale.US, "%d.%02d", yuan, cents)
}
