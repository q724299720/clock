package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.SmsBill
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit

enum class CardCycleSortMode(val label: String) {
    SHORTEST_SINCE_STATEMENT("距账单日最短"),
    LONGEST_GRACE_PERIOD("免息期最长")
}

data class CreditCardProfile(
    val bankName: String,
    val cardLast4: String? = null,
    val statementDay: Int,
    val dueDay: Int? = null,
    val graceDays: Int? = null,
    val isManual: Boolean = false,
    val hidden: Boolean = false,
    val updatedAt: Long = 0L
)

data class CreditCardCycleAdvice(
    val profile: CreditCardProfile,
    val lastStatementDate: LocalDate,
    val nextStatementDate: LocalDate,
    val estimatedDueDate: LocalDate,
    val daysSinceStatement: Int,
    val daysUntilNextStatement: Int,
    val estimatedGracePeriodDays: Int,
    val isStatementDayToday: Boolean
) {
    val bankName: String get() = profile.bankName
    val cardLast4: String? get() = profile.cardLast4
    val displayName: String
        get() = if (!cardLast4.isNullOrBlank()) "$bankName · $cardLast4" else bankName
}

object CreditCardCycleCalculator {

    /**
     * Standard domestic credit card statement-day-to-due-day grace days used as fallback/validation
     * when SMS/email does not explicitly state the statement day.
     */
    val DEFAULT_BANK_GRACE_DAYS: Map<String, Int> = mapOf(
        "农业银行" to 25,
        "工商银行" to 25,
        "交通银行" to 25,
        "建设银行" to 20,
        "中国银行" to 20,
        "邮储银行" to 20,
        "浙商银行" to 20,
        "浦发银行" to 20,
        "民生银行" to 20,
        "兴业银行" to 20,
        "广发银行" to 20,
        "华夏银行" to 20,
        "杭州银行" to 20,
        "上海银行" to 20,
        "北京银行" to 20,
        "南京银行" to 20,
        "江苏银行" to 20,
        "中信银行" to 19,
        "招商银行" to 18,
        "宁波银行" to 18,
        "光大银行" to 18,
        "平安银行" to 18
    )

    private const val FALLBACK_GRACE_DAYS = 20

    private val EXPLICIT_STATEMENT_YMD_REGEX = Regex(
        "(?:账单日|结账日|出账日|statement\\s*date)[^\\n。；;0-9]{0,12}(\\d{4})[年\\-/.](\\d{1,2})[月\\-/.](\\d{1,2})[日号]?",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_STATEMENT_MD_REGEX = Regex(
        "(?:账单日|结账日|出账日|statement\\s*date)[^\\n。；;0-9]{0,12}(\\d{1,2})[月\\-/.](\\d{1,2})[日号]?",
        RegexOption.IGNORE_CASE
    )
    private val EXPLICIT_STATEMENT_DAY_ONLY_REGEX = Regex(
        "(?:每月(\\d{1,2})[日号]?(?:为|是)?(?:您的)?(?:账单日|结账日|出账日)|(?:账单日|结账日|出账日)[^\\n。；;0-9]{0,10}(?:每月)?(\\d{1,2})[日号])"
    )

    fun defaultGraceDays(bankName: String): Int =
        DEFAULT_BANK_GRACE_DAYS[bankName] ?: FALLBACK_GRACE_DAYS

    fun extractStatementDayFromText(text: String): Int? {
        EXPLICIT_STATEMENT_YMD_REGEX.find(text)?.groupValues?.getOrNull(3)?.toIntOrNull()?.let { d ->
            if (d in 1..31) return d
        }
        EXPLICIT_STATEMENT_MD_REGEX.find(text)?.groupValues?.getOrNull(2)?.toIntOrNull()?.let { d ->
            if (d in 1..31) return d
        }
        EXPLICIT_STATEMENT_DAY_ONLY_REGEX.find(text)?.let { m ->
            val d = (m.groupValues.getOrNull(1)?.takeIf(String::isNotBlank)
                ?: m.groupValues.getOrNull(2)?.takeIf(String::isNotBlank))?.toIntOrNull()
            if (d != null && d in 1..31) return d
        }
        return null
    }

    /**
     * Infers credit card profiles from stored bills + explicit parsed statement days,
     * strictly preserving any manually calibrated profile (isManual == true) and hidden flags.
     */
    fun inferProfilesFromBills(
        bills: List<SmsBill>,
        existingProfiles: List<CreditCardProfile>,
        explicitStatementDaysByBank: Map<String, Int> = emptyMap(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        nowMillis: Long = System.currentTimeMillis()
    ): List<CreditCardProfile> {
        val existingByBank = existingProfiles.associateBy { it.bankName }
        val ccBillsByBank = bills
            .filter { it.category == BillCategory.CREDIT_CARD && !it.isDismissed }
            .groupBy { it.institution }

        val allBanks = (existingByBank.keys + ccBillsByBank.keys).distinct()
        val result = mutableListOf<CreditCardProfile>()

        for (bank in allBanks) {
            val existing = existingByBank[bank]
            val bankBills = ccBillsByBank[bank].orEmpty().sortedByDescending { it.smsDate }
            val latestLast4 = bankBills.firstNotNullOfOrNull { it.cardLast4?.takeIf(String::isNotBlank) }
                ?: existing?.cardLast4

            if (existing != null && existing.isManual) {
                result += existing.copy(cardLast4 = existing.cardLast4 ?: latestLast4)
                continue
            }

            if (bankBills.isEmpty()) {
                if (existing != null) result += existing
                continue
            }

            // 1. Due day mode across history (tie-broken by most recent bill)
            val billsWithDue = bankBills.filter { it.dueDate != null }
            val dueDay = computeDayMode(billsWithDue.map { it.dueDate!!.dayOfMonth })
                ?: existing?.dueDay

            // 2. Explicit statement day (from parser map or rawSnippet)
            val explicitDay = explicitStatementDaysByBank[bank]?.takeIf { it in 1..31 }
                ?: bankBills.firstNotNullOfOrNull { extractStatementDayFromText(it.rawSnippet) }

            val bankDefaultGrace = defaultGraceDays(bank)

            // 3. Infer statement day from initial bill receipt dates (excluding late unpaid-balance reminders)
            val initialBills = billsWithDue.filterNot { isRemainingReminderSnippet(it.rawSnippet) }
            val validReceiptDays = initialBills.mapNotNull { bill ->
                if (bill.smsDate <= 0L) return@mapNotNull null
                val received = Instant.ofEpochMilli(bill.smsDate).atZone(zoneId).toLocalDate()
                val diff = ChronoUnit.DAYS.between(received, bill.dueDate!!).toInt()
                if (diff in 14..28) received.dayOfMonth to diff else null
            }

            val inferredFromDue = billsWithDue.firstOrNull()?.dueDate
                ?.minusDays(bankDefaultGrace.toLong())
                ?.dayOfMonth

            val inferredStatementDay = when {
                explicitDay != null -> explicitDay
                // If multiple months show consistent initial bill receipt day (e.g. 2+ occurrences of the same day),
                // and it's within realistic grace period range (14..28 days before due), trust the receipt day
                validReceiptDays.size >= 2 -> {
                    val dayCounts = validReceiptDays.groupingBy { it.first }.eachCount()
                    val topDay = dayCounts.maxByOrNull { it.value }
                    if (topDay != null && topDay.value >= 2) {
                        topDay.key
                    } else {
                        inferredFromDue ?: validReceiptDays.first().first
                    }
                }
                inferredFromDue != null -> inferredFromDue
                validReceiptDays.isNotEmpty() -> validReceiptDays.first().first
                else -> existing?.statementDay
            } ?: continue

            val graceDays = if (dueDay != null) {
                val sampleRef = billsWithDue.firstOrNull()?.dueDate
                if (sampleRef != null) {
                    val sampleStmt = computeLastStatementOnOrBefore(sampleRef.minusDays(12), inferredStatementDay)
                    ChronoUnit.DAYS.between(sampleStmt, sampleRef).toInt().coerceIn(14, 30)
                } else {
                    bankDefaultGrace
                }
            } else {
                bankDefaultGrace
            }

            result += CreditCardProfile(
                bankName = bank,
                cardLast4 = latestLast4,
                statementDay = inferredStatementDay.coerceIn(1, 31),
                dueDay = dueDay?.coerceIn(1, 31),
                graceDays = graceDays,
                isManual = false,
                hidden = existing?.hidden ?: false,
                updatedAt = nowMillis
            )
        }

        return result
    }

    /**
     * Computes today's billing cycle status and estimated grace period for a single credit card.
     */
    fun computeAdvice(
        profile: CreditCardProfile,
        today: LocalDate
    ): CreditCardCycleAdvice {
        val stmtDay = profile.statementDay.coerceIn(1, 31)
        val thisYm = YearMonth.from(today)
        val thisMonthStmt = clampedDay(thisYm, stmtDay)

        val lastStatementDate: LocalDate
        val nextStatementDate: LocalDate
        if (!today.isBefore(thisMonthStmt)) {
            lastStatementDate = thisMonthStmt
            nextStatementDate = clampedDay(thisYm.plusMonths(1), stmtDay)
        } else {
            lastStatementDate = clampedDay(thisYm.minusMonths(1), stmtDay)
            nextStatementDate = thisMonthStmt
        }

        val daysSinceStatement = ChronoUnit.DAYS.between(lastStatementDate, today).toInt().coerceAtLeast(0)
        val isStatementDayToday = daysSinceStatement == 0
        val daysUntilNextStatement = ChronoUnit.DAYS.between(today, nextStatementDate).toInt().coerceAtLeast(1)

        // Estimated due date for the next statement (purchase made after today's statement day)
        val estimatedDueDate = computeDueDateForStatement(
            statementDate = nextStatementDate,
            dueDay = profile.dueDay,
            graceDays = profile.graceDays ?: defaultGraceDays(profile.bankName)
        )
        val gracePeriodDays = ChronoUnit.DAYS.between(today, estimatedDueDate).toInt().coerceAtLeast(1)

        return CreditCardCycleAdvice(
            profile = profile,
            lastStatementDate = lastStatementDate,
            nextStatementDate = nextStatementDate,
            estimatedDueDate = estimatedDueDate,
            daysSinceStatement = daysSinceStatement,
            daysUntilNextStatement = daysUntilNextStatement,
            estimatedGracePeriodDays = gracePeriodDays,
            isStatementDayToday = isStatementDayToday
        )
    }

    /**
     * Ranks visible credit cards for swiping today.
     *
     * Default mode ([CardCycleSortMode.SHORTEST_SINCE_STATEMENT]):
     * - Cards where statement day just passed (daysSinceStatement >= 1) strictly come before
     *   cards whose statement day is TODAY (daysSinceStatement == 0, which risks posting into current cycle).
     * - Among passed cards, strictly ascending by [CreditCardCycleAdvice.daysSinceStatement] (1 day ago beats 2 days ago),
     *   tie-broken by longest [CreditCardCycleAdvice.estimatedGracePeriodDays].
     */
    fun rankForToday(
        profiles: List<CreditCardProfile>,
        today: LocalDate,
        sortMode: CardCycleSortMode = CardCycleSortMode.SHORTEST_SINCE_STATEMENT
    ): List<CreditCardCycleAdvice> {
        val visible = profiles.filter { !it.hidden }
        if (visible.isEmpty()) return emptyList()

        val advices = visible.map { computeAdvice(it, today) }
        return when (sortMode) {
            CardCycleSortMode.SHORTEST_SINCE_STATEMENT -> advices.sortedWith(
                compareBy<CreditCardCycleAdvice>(
                    { it.isStatementDayToday },
                    { it.daysSinceStatement },
                    { -it.estimatedGracePeriodDays },
                    { it.bankName }
                )
            )

            CardCycleSortMode.LONGEST_GRACE_PERIOD -> advices.sortedWith(
                compareBy<CreditCardCycleAdvice>(
                    { it.isStatementDayToday },
                    { -it.estimatedGracePeriodDays },
                    { it.daysSinceStatement },
                    { it.bankName }
                )
            )
        }
    }

    private fun computeDueDateForStatement(
        statementDate: LocalDate,
        dueDay: Int?,
        graceDays: Int
    ): LocalDate {
        if (dueDay != null && dueDay in 1..31) {
            val stmtYm = YearMonth.from(statementDate)
            val sameMonthDue = clampedDay(stmtYm, dueDay)
            val sameMonthDiff = ChronoUnit.DAYS.between(statementDate, sameMonthDue).toInt()
            if (sameMonthDiff in 12..35) {
                return sameMonthDue
            }
            val nextMonthDue = clampedDay(stmtYm.plusMonths(1), dueDay)
            val nextMonthDiff = ChronoUnit.DAYS.between(statementDate, nextMonthDue).toInt()
            if (nextMonthDiff in 12..35) {
                return nextMonthDue
            }
        }
        return statementDate.plusDays(graceDays.coerceIn(12, 35).toLong())
    }

    private fun computeLastStatementOnOrBefore(anchor: LocalDate, statementDay: Int): LocalDate {
        val ym = YearMonth.from(anchor)
        val candidate = clampedDay(ym, statementDay)
        return if (!anchor.isBefore(candidate)) candidate else clampedDay(ym.minusMonths(1), statementDay)
    }

    private fun clampedDay(ym: YearMonth, day: Int): LocalDate =
        ym.atDay(day.coerceIn(1, ym.lengthOfMonth()))

    private fun computeDayMode(days: List<Int>): Int? {
        if (days.isEmpty()) return null
        val counts = LinkedHashMap<Int, Int>()
        for (d in days) {
            counts[d] = (counts[d] ?: 0) + 1
        }
        return counts.maxByOrNull { it.value }?.key
    }

    private fun isRemainingReminderSnippet(snippet: String): Boolean =
        snippet.contains("未还金额") || snippet.contains("还需还款") || snippet.contains("剩余未还")
}
