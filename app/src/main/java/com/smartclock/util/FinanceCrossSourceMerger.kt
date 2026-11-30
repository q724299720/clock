package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.FinanceDataSource
import com.smartclock.domain.model.SmsTxType
import com.smartclock.domain.model.formatMoney
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

enum class RepaymentKind {
    EXPLICIT_PAID_OFF,
    AUTO_DEDUCT,
    DIRECT_REPAYMENT,
    CROSS_BANK_DEBIT
}

data class ParsedFinanceBill(
    val dedupKey: String,
    val sourceId: Long,
    val sourceDate: Long,
    val category: BillCategory,
    val institution: String,
    val cardLast4: String? = null,
    val itemTitle: String? = null,
    val amountCents: Long,
    val minPayCents: Long? = null,
    val dueDate: LocalDate? = null,
    val billMonth: String,
    val currency: String = "CNY",
    val source: FinanceDataSource = FinanceDataSource.SMS,
    val isPaid: Boolean = false,
    val paidCents: Long = 0L,
    val paidReason: String? = null,
    val rawSnippet: String,
    val isRemainingUpdateOnly: Boolean = false,
    val reconcileTrail: String? = null,
    val statementDay: Int? = null
)

data class ParsedFinanceTx(
    val dedupKey: String,
    val sourceId: Long,
    val bankName: String,
    val cardLast4: String? = null,
    val amountCents: Long,
    val txTime: Long,
    val txMonth: String,
    val txType: SmsTxType,
    val currency: String = "CNY",
    val source: FinanceDataSource = FinanceDataSource.SMS,
    val summary: String,
    val merchant: String? = null
)

data class ParsedRepaymentEvent(
    val institution: String?,
    val cardLast4: String? = null,
    val amountCents: Long = 0L,
    val remainingCents: Long? = null,
    val eventTime: Long,
    val billMonthHint: String? = null,
    val kind: RepaymentKind,
    val sourceLabel: String,
    val currency: String = "CNY",
    val linkedDebitTxKey: String? = null
)

data class ParsedIncomingCredit(
    val amountCents: Long,
    val eventTime: Long,
    val cardLast4: String? = null
)

data class MergedFinanceResult(
    val bills: List<ParsedFinanceBill>,
    val transactions: List<ParsedFinanceTx>
)

/**
 * Unified cross-source merger and 3-layer repayment reconciliation engine for SMS + Email.
 *
 * - Merges duplicate bills across SMS and Email into MERGED while preserving complete fields.
 * - Merges duplicate spend transactions across SMS <-> Email within +-2 days & exact amount,
 *   enriching merchant name from email statements without double-counting.
 * - Runs 3-layer repayment reconciliation:
 *   L1: Explicit paid-off / auto-deduction / bank-reported remaining unpaid update.
 *   L2: Same-institution FIFO multi-payment cumulative matching.
 *   L3: Conservative cross-bank debit exact-amount matching (>= 50 CNY, 1-to-1 non-reusable).
 */
object FinanceCrossSourceMerger {

    private const val TWO_DAYS_MS = 2L * 86_400_000L
    private const val ONE_DAY_MS = 86_400_000L
    private const val FIVE_MIN_MS = 5L * 60_000L
    private const val L3_MIN_AMOUNT_CENTS = 5_000L // 50.00 CNY
    private val TRAIL_TIME_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)

    private fun fmtTime(millis: Long, zoneId: ZoneId): String =
        Instant.ofEpochMilli(millis).atZone(zoneId).format(TRAIL_TIME_FMT)

    fun mergeAndReconcile(
        smsBills: List<ParsedFinanceBill>,
        smsTransactions: List<ParsedFinanceTx>,
        smsRepayments: List<ParsedRepaymentEvent>,
        emailBills: List<ParsedFinanceBill> = emptyList(),
        emailTransactions: List<ParsedFinanceTx> = emptyList(),
        emailRepayments: List<ParsedRepaymentEvent> = emptyList(),
        smsIncomingCredits: List<ParsedIncomingCredit> = emptyList(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): MergedFinanceResult {
        // 1. Merge bills across SMS + Email chronologically
        val billsByKey = linkedMapOf<String, MutableBill>()
        val allBills = (smsBills + emailBills).sortedBy { it.sourceDate }
        for (incoming in allBills) {
            val existing = billsByKey[incoming.dedupKey]
            if (existing == null) {
                billsByKey[incoming.dedupKey] = MutableBill(incoming, zoneId)
            } else {
                existing.mergeFrom(incoming, zoneId)
            }
        }

        // 2. Run 3-layer repayment reconciliation
        val allRepayments = (smsRepayments + emailRepayments).sortedBy { it.eventTime }
        val billsList = billsByKey.values.toList()

        // Pass 1: L1 + L2 (explicit paid-off, auto-deduct, direct single/multi repayments)
        for (event in allRepayments) {
            if (event.kind == RepaymentKind.CROSS_BANK_DEBIT) continue
            applySameInstitutionRepayment(billsList, event, zoneId)
        }

        // Pass 2: L3 (conservative cross-bank debit exact-amount matching + partial-tail matching)
        val debits = allRepayments
            .filter { it.kind == RepaymentKind.CROSS_BANK_DEBIT && it.amountCents >= 100L }
            .toMutableList()
        val consumedDebitTxKeys = mutableSetOf<String>()
        if (debits.isNotEmpty()) {
            applyCrossBankDebitReconciliation(billsList, debits, zoneId, consumedDebitTxKeys)
        }

        // Defense #3 against double-counting:
        // (a) Drop paired own-account self-transfers (+-5 min exact-amount outgoing + incoming credit)
        // (b) Drop debit outflows matching an explicit credit-card/loan repayment (+-2 days, 1-to-1)
        // (c) Drop debit outflows matching any credit-card/loan bill's exact full amount within its due window (1-to-1)
        val usedIncomingIndices = mutableSetOf<Int>()
        val explicitRepaySignals = allRepayments
            .filter { it.kind != RepaymentKind.CROSS_BANK_DEBIT && it.amountCents > 0L }
            .sortedBy { it.eventTime }
        val usedRepayIndices = mutableSetOf<Int>()
        val billAmountCandidates = billsList.filter {
            it.currency == "CNY" &&
                (it.category == BillCategory.CREDIT_CARD || it.category == BillCategory.LOAN) &&
                it.amountCents >= 100L
        }
        val usedBillIndices = mutableSetOf<Int>()

        val filteredSmsTxs = smsTransactions.filter { tx ->
            if (!tx.txType.isDebit) return@filter true
            if (tx.dedupKey in consumedDebitTxKeys) return@filter false

            // (a) Paired own-account self-transfer check (+-5 min exact amount)
            if (tx.txType == SmsTxType.DEBIT_TRANSFER && smsIncomingCredits.isNotEmpty()) {
                val creditIdx = smsIncomingCredits.indices.firstOrNull { idx ->
                    if (idx in usedIncomingIndices) return@firstOrNull false
                    val c = smsIncomingCredits[idx]
                    c.amountCents == tx.amountCents &&
                        kotlin.math.abs(c.eventTime - tx.txTime) <= FIVE_MIN_MS &&
                        (c.cardLast4 == null || tx.cardLast4 == null || c.cardLast4 != tx.cardLast4)
                }
                if (creditIdx != null) {
                    usedIncomingIndices += creditIdx
                    return@filter false
                }
            }

            // (b) Exact match against explicit repayment event (+-2 days)
            val matchedRepayIdx = explicitRepaySignals.indices.firstOrNull { idx ->
                if (idx in usedRepayIndices) return@firstOrNull false
                val ev = explicitRepaySignals[idx]
                ev.amountCents == tx.amountCents &&
                    kotlin.math.abs(ev.eventTime - tx.txTime) <= TWO_DAYS_MS
            }
            if (matchedRepayIdx != null) {
                usedRepayIndices += matchedRepayIdx
                return@filter false
            }

            // (c) Exact match against any credit-card/loan bill amount inside its billing-to-due window
            val isSignificantOrNonRound = tx.amountCents >= L3_MIN_AMOUNT_CENTS || (tx.amountCents % 100L != 0L)
            if (isSignificantOrNonRound) {
                val matchedBillIdx = billAmountCandidates.indices.firstOrNull { idx ->
                    if (idx in usedBillIndices) return@firstOrNull false
                    val b = billAmountCandidates[idx]
                    if (b.amountCents != tx.amountCents) return@firstOrNull false
                    val winStart = b.sourceDate - ONE_DAY_MS
                    val winEnd = (b.dueDate?.plusDays(5)
                        ?: Instant.ofEpochMilli(b.sourceDate).atZone(zoneId).toLocalDate().plusDays(35))
                        .plusDays(1)
                        .atStartOfDay(zoneId)
                        .toInstant()
                        .toEpochMilli()
                    tx.txTime in winStart..winEnd
                }
                if (matchedBillIdx != null) {
                    usedBillIndices += matchedBillIdx
                    return@filter false
                }
            }
            true
        }

        // 3. Cross-source transaction deduplication & enrichment
        val mergedTxs = mergeTransactions(filteredSmsTxs, emailTransactions)

        return MergedFinanceResult(
            bills = billsList.map { it.toImmutable() },
            transactions = mergedTxs
        )
    }

    private fun applySameInstitutionRepayment(
        bills: List<MutableBill>,
        event: ParsedRepaymentEvent,
        zoneId: ZoneId
    ) {
        val inst = event.institution ?: return
        val candidates = bills.filter { bill ->
            if (bill.isPaid) return@filter false
            if (bill.institution != inst) return@filter false
            if (bill.currency != event.currency) return@filter false
            val cardOk = event.cardLast4 == null || bill.cardLast4 == null || event.cardLast4 == bill.cardLast4
            if (!cardOk) return@filter false
            isEventInBillWindow(bill, event, zoneId)
        }.sortedWith(
            compareByDescending<MutableBill> {
                event.billMonthHint != null && it.billMonth == event.billMonthHint
            }.thenBy { it.dueDate ?: LocalDate.MAX }
                .thenBy { it.sourceDate }
        )

        if (candidates.isEmpty()) return

        when (event.kind) {
            RepaymentKind.EXPLICIT_PAID_OFF -> {
                val target = candidates.first()
                target.isPaid = true
                target.paidCents = maxOf(target.paidCents, event.amountCents, target.amountCents)
                target.paidReason = event.sourceLabel
                val amtStr = if (event.amountCents > 0L) " ${formatMoney(event.amountCents, event.currency)}" else ""
                target.addTrail("${fmtTime(event.eventTime, zoneId)} ${event.sourceLabel}$amtStr → 已结清")
            }

            RepaymentKind.AUTO_DEDUCT -> {
                val target = candidates.first()
                target.paidCents += event.amountCents
                target.repaymentCount++
                target.lastRepaymentTime = maxOf(target.lastRepaymentTime, event.eventTime)
                val tolerance = if (target.category == BillCategory.LOAN) 100L else 1L
                if (target.amountCents == 0L || target.paidCents >= target.amountCents - tolerance) {
                    target.isPaid = true
                    target.paidCents = maxOf(target.paidCents, target.amountCents)
                    target.paidReason = event.sourceLabel
                    target.addTrail("${fmtTime(event.eventTime, zoneId)} 自动扣款 ${formatMoney(event.amountCents, event.currency)} → 自动核销已付")
                } else {
                    target.addTrail("${fmtTime(event.eventTime, zoneId)} 自动扣款 ${formatMoney(event.amountCents, event.currency)}（已累计 ${formatMoney(target.paidCents, target.currency)}）")
                }
            }

            RepaymentKind.DIRECT_REPAYMENT -> {
                val target = candidates.first()
                target.lastRepaymentTime = maxOf(target.lastRepaymentTime, event.eventTime)
                val explicitRemaining = event.remainingCents
                if (explicitRemaining != null) {
                    target.repaymentCount++
                    if (explicitRemaining <= 0L) {
                        target.isPaid = true
                        target.paidCents = maxOf(target.paidCents + event.amountCents, target.amountCents)
                        target.paidReason = "已还清"
                        target.addTrail("${fmtTime(event.eventTime, zoneId)} 还款 ${formatMoney(event.amountCents, event.currency)} → 本期已还清")
                    } else {
                        if (target.amountCents < explicitRemaining) {
                            target.amountCents = explicitRemaining + event.amountCents
                            target.paidCents = event.amountCents
                        } else {
                            target.paidCents = target.amountCents - explicitRemaining
                        }
                        target.addTrail("${fmtTime(event.eventTime, zoneId)} 部分还款 ${formatMoney(event.amountCents, event.currency)}（仍剩 ${formatMoney(explicitRemaining, event.currency)}）")
                    }
                } else {
                    var pool = event.amountCents
                    for (bill in candidates) {
                        if (pool <= 0L) break
                        val needed = (bill.amountCents - bill.paidCents).coerceAtLeast(0L)
                        if (needed == 0L) continue
                        val applied = minOf(pool, needed)
                        bill.paidCents += applied
                        bill.repaymentCount++
                        bill.lastRepaymentTime = maxOf(bill.lastRepaymentTime, event.eventTime)
                        pool -= applied
                        if (bill.paidCents >= bill.amountCents - 1L) {
                            bill.isPaid = true
                            bill.paidReason = if (bill.repaymentCount > 1) "多笔累计还清" else event.sourceLabel
                            bill.addTrail("${fmtTime(event.eventTime, zoneId)} 还款 ${formatMoney(applied, event.currency)} → ${bill.paidReason}")
                        } else {
                            bill.addTrail("${fmtTime(event.eventTime, zoneId)} 还款 ${formatMoney(applied, event.currency)}（累计已还 ${formatMoney(bill.paidCents, bill.currency)}）")
                        }
                    }
                }
            }

            RepaymentKind.CROSS_BANK_DEBIT -> Unit
        }
    }

    private fun applyCrossBankDebitReconciliation(
        bills: List<MutableBill>,
        debits: MutableList<ParsedRepaymentEvent>,
        zoneId: ZoneId,
        consumedDebitTxKeys: MutableSet<String>
    ) {
        val usedIndices = hashSetOf<Int>()
        val targetBills = bills
            .filter {
                !it.isPaid &&
                    it.currency == "CNY" &&
                    (it.category == BillCategory.CREDIT_CARD || it.category == BillCategory.LOAN) &&
                    it.remainingCents >= 100L
            }
            .sortedWith(
                compareByDescending<MutableBill> { it.paidCents > 0L }
                    .thenBy { it.dueDate ?: LocalDate.MAX }
            )

        for (bill in targetBills) {
            val remaining = bill.remainingCents
            val isPartialTail = bill.paidCents > 0L
            if (!isPartialTail && remaining < L3_MIN_AMOUNT_CENTS) continue

            val windowStart = bill.sourceDate - ONE_DAY_MS
            val windowEnd = (bill.dueDate?.plusDays(5)
                ?: Instant.ofEpochMilli(bill.sourceDate).atZone(zoneId).toLocalDate().plusDays(35))
                .plusDays(1)
                .atStartOfDay(zoneId)
                .toInstant()
                .toEpochMilli()

            // 1) Exact single-debit match (to the exact cent)
            val exactIdx = debits.indices.firstOrNull { idx ->
                val d = debits[idx]
                if (idx in usedIndices || d.amountCents != remaining) return@firstOrNull false
                if (d.eventTime !in windowStart..windowEnd) return@firstOrNull false
                if (isPartialTail && remaining < L3_MIN_AMOUNT_CENTS) {
                    val hasNonRoundCents = remaining % 100L != 0L
                    val nearPartialRepay = bill.lastRepaymentTime > 0L &&
                        kotlin.math.abs(d.eventTime - bill.lastRepaymentTime) <= ONE_DAY_MS
                    hasNonRoundCents || nearPartialRepay
                } else {
                    true
                }
            }
            if (exactIdx != null) {
                val matched = debits[exactIdx]
                usedIndices += exactIdx
                matched.linkedDebitTxKey?.let { consumedDebitTxKeys += it }
                bill.isPaid = true
                bill.paidCents = bill.amountCents
                bill.paidReason = if (isPartialTail) "多笔累计+借记卡尾款核销" else "借记卡同额支取核销"
                val cardHint = matched.cardLast4?.let { "尾号$it " }.orEmpty()
                bill.addTrail("${fmtTime(matched.eventTime, zoneId)} 借记卡${cardHint}同额支取 ${formatMoney(remaining, bill.currency)} → ${bill.paidReason}")
                continue
            }

            if (remaining < L3_MIN_AMOUNT_CENTS) continue

            // 2) Same-day 2-transfer sum match (for split repayment from debit card)
            val eligibleIdx = debits.indices.filter { idx ->
                idx !in usedIndices &&
                    debits[idx].amountCents in L3_MIN_AMOUNT_CENTS until remaining &&
                    debits[idx].eventTime in windowStart..windowEnd
            }
            var matchedPair: Pair<Int, Int>? = null
            outer@ for (i in eligibleIdx.indices) {
                val idxA = eligibleIdx[i]
                val dateA = Instant.ofEpochMilli(debits[idxA].eventTime).atZone(zoneId).toLocalDate()
                for (j in i + 1 until eligibleIdx.size) {
                    val idxB = eligibleIdx[j]
                    val dateB = Instant.ofEpochMilli(debits[idxB].eventTime).atZone(zoneId).toLocalDate()
                    if (dateA == dateB && debits[idxA].amountCents + debits[idxB].amountCents == remaining) {
                        matchedPair = idxA to idxB
                        break@outer
                    }
                }
            }
            if (matchedPair != null) {
                val dA = debits[matchedPair.first]
                val dB = debits[matchedPair.second]
                usedIndices += matchedPair.first
                usedIndices += matchedPair.second
                dA.linkedDebitTxKey?.let { consumedDebitTxKeys += it }
                dB.linkedDebitTxKey?.let { consumedDebitTxKeys += it }
                bill.isPaid = true
                bill.paidCents = bill.amountCents
                bill.paidReason = "多笔同额支取核销"
                bill.addTrail(
                    "${fmtTime(dB.eventTime, zoneId)} 当日两笔借记卡支取 ${formatMoney(dA.amountCents, bill.currency)} + ${formatMoney(dB.amountCents, bill.currency)} → 多笔同额支取核销"
                )
            }
        }
    }

    private fun isEventInBillWindow(
        bill: MutableBill,
        event: ParsedRepaymentEvent,
        zoneId: ZoneId
    ): Boolean {
        if (event.billMonthHint != null && event.billMonthHint == bill.billMonth) {
            return true
        }
        val windowStart = bill.sourceDate - ONE_DAY_MS
        val dueEnd = (bill.dueDate?.plusDays(12)
            ?: Instant.ofEpochMilli(bill.sourceDate).atZone(zoneId).toLocalDate().plusDays(45))
            .plusDays(1)
            .atStartOfDay(zoneId)
            .toInstant()
            .toEpochMilli()
        return event.eventTime in windowStart..dueEnd
    }

    private fun mergeTransactions(
        smsTransactions: List<ParsedFinanceTx>,
        emailTransactions: List<ParsedFinanceTx>
    ): List<ParsedFinanceTx> {
        val resultByKey = linkedMapOf<String, ParsedFinanceTx>()

        // Seed SMS transactions first
        for (tx in smsTransactions) {
            val existing = resultByKey[tx.dedupKey]
            if (existing == null || (tx.txType == SmsTxType.BILL_SUMMARY && tx.amountCents > existing.amountCents)) {
                resultByKey[tx.dedupKey] = tx
            }
        }

        // Merge Email transactions with cross-source deduplication
        for (emailTx in emailTransactions) {
            if (emailTx.txType == SmsTxType.BILL_SUMMARY) {
                val existing = resultByKey[emailTx.dedupKey]
                if (existing == null) {
                    resultByKey[emailTx.dedupKey] = emailTx
                } else {
                    resultByKey[emailTx.dedupKey] = existing.copy(
                        amountCents = maxOf(existing.amountCents, emailTx.amountCents),
                        source = combineSource(existing.source, emailTx.source),
                        merchant = existing.merchant ?: emailTx.merchant
                    )
                }
                continue
            }

            // SPEND: try to match an existing SMS spend transaction within +-2 days & exact amount
            val matchedEntry = resultByKey.entries.firstOrNull { (_, existing) ->
                existing.txType == SmsTxType.SPEND &&
                    existing.source == FinanceDataSource.SMS &&
                    existing.bankName == emailTx.bankName &&
                    existing.currency == emailTx.currency &&
                    existing.amountCents == emailTx.amountCents &&
                    (existing.cardLast4 == null || emailTx.cardLast4 == null || existing.cardLast4 == emailTx.cardLast4) &&
                    kotlin.math.abs(existing.txTime - emailTx.txTime) <= TWO_DAYS_MS
            }
            if (matchedEntry != null) {
                val smsTx = matchedEntry.value
                val enrichedMerchant = emailTx.merchant?.takeIf { it.isNotBlank() } ?: smsTx.merchant
                val enrichedSummary = enrichedMerchant ?: smsTx.summary
                resultByKey[matchedEntry.key] = smsTx.copy(
                    source = FinanceDataSource.MERGED,
                    merchant = enrichedMerchant,
                    summary = enrichedSummary,
                    cardLast4 = smsTx.cardLast4 ?: emailTx.cardLast4
                )
            } else {
                resultByKey.putIfAbsent(emailTx.dedupKey, emailTx)
            }
        }

        return resultByKey.values.toList()
    }

    private fun combineSource(a: FinanceDataSource, b: FinanceDataSource): FinanceDataSource =
        if (a == b) a else FinanceDataSource.MERGED

    private class MutableBill(initial: ParsedFinanceBill, zoneId: ZoneId) {
        val dedupKey: String = initial.dedupKey
        var sourceId: Long = initial.sourceId
        var sourceDate: Long = initial.sourceDate
        val category: BillCategory = initial.category
        val institution: String = initial.institution
        var cardLast4: String? = initial.cardLast4
        var itemTitle: String? = initial.itemTitle
        var amountCents: Long = initial.amountCents
        var minPayCents: Long? = initial.minPayCents
        var dueDate: LocalDate? = initial.dueDate
        val billMonth: String = initial.billMonth
        val currency: String = initial.currency
        var source: FinanceDataSource = initial.source
        var isPaid: Boolean = initial.isPaid
        var paidCents: Long = initial.paidCents
        var paidReason: String? = initial.paidReason
        var rawSnippet: String = initial.rawSnippet
        var statementDay: Int? = initial.statementDay
        var repaymentCount: Int = 0
        var lastRepaymentTime: Long = 0L
        private val trailEntries = mutableListOf<String>()

        init {
            val amtText = if (initial.amountCents > 0L) formatMoney(initial.amountCents, initial.currency) else "待续费"
            val dueHint = initial.dueDate?.let { "（到期日 $it）" }.orEmpty()
            trailEntries += "${fmtTime(initial.sourceDate, zoneId)} 识别账单 $amtText$dueHint · 来源：${initial.source.label}"
        }

        fun addTrail(line: String) {
            if (trailEntries.lastOrNull() != line) {
                trailEntries += line
            }
        }

        val remainingCents: Long
            get() = if (isPaid) 0L else (amountCents - paidCents).coerceAtLeast(0L)

        fun mergeFrom(incoming: ParsedFinanceBill, zoneId: ZoneId) {
            source = combineSource(source, incoming.source)
            cardLast4 = cardLast4 ?: incoming.cardLast4
            itemTitle = itemTitle ?: incoming.itemTitle
            minPayCents = incoming.minPayCents ?: minPayCents
            dueDate = incoming.dueDate ?: dueDate
            statementDay = statementDay ?: incoming.statementDay
            if (incoming.sourceDate >= sourceDate) {
                sourceId = incoming.sourceId
                sourceDate = incoming.sourceDate
                rawSnippet = incoming.rawSnippet
            }
            if (incoming.amountCents > 0L) {
                if (incoming.isRemainingUpdateOnly && amountCents > incoming.amountCents) {
                    val impliedPaid = amountCents - incoming.amountCents
                    paidCents = maxOf(paidCents, impliedPaid)
                    addTrail(
                        "${fmtTime(incoming.sourceDate, zoneId)} 更新未还余额 ${formatMoney(incoming.amountCents, currency)}（${incoming.source.label}）"
                    )
                } else {
                    if (incoming.amountCents > amountCents) {
                        addTrail(
                            "${fmtTime(incoming.sourceDate, zoneId)} 合并完整账单 ${formatMoney(incoming.amountCents, currency)}（${incoming.source.label}）"
                        )
                    }
                    amountCents = maxOf(amountCents, incoming.amountCents)
                }
            }
            if (incoming.isPaid) {
                isPaid = true
                paidCents = maxOf(paidCents, incoming.paidCents, amountCents)
                paidReason = incoming.paidReason ?: paidReason
            }
        }

        fun toImmutable(): ParsedFinanceBill = ParsedFinanceBill(
            dedupKey = dedupKey,
            sourceId = sourceId,
            sourceDate = sourceDate,
            category = category,
            institution = institution,
            cardLast4 = cardLast4,
            itemTitle = itemTitle,
            amountCents = amountCents,
            minPayCents = minPayCents,
            dueDate = dueDate,
            billMonth = billMonth,
            currency = currency,
            source = source,
            isPaid = isPaid,
            paidCents = paidCents,
            paidReason = paidReason,
            rawSnippet = rawSnippet,
            reconcileTrail = trailEntries.joinToString("\n"),
            statementDay = statementDay
        )
    }
}
