package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.FinanceDataSource
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.SmsTransaction
import com.smartclock.domain.model.SmsTxType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class FinanceAnalyticsEngineTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private fun tx(
        id: Long,
        bank: String,
        cents: Long,
        date: LocalDate,
        type: SmsTxType = SmsTxType.SPEND,
        merchant: String? = null,
        summary: String = "消费"
    ) = SmsTransaction(
        id = id,
        dedupKey = "tx_$id",
        smsId = id,
        bankName = bank,
        cardLast4 = "6895",
        amountCents = cents,
        txTime = date.atTime(12, 0).atZone(zone).toInstant().toEpochMilli(),
        txMonth = date.toString().substring(0, 7),
        txType = type,
        summary = summary,
        currency = "CNY",
        source = FinanceDataSource.SMS,
        merchant = merchant
    )

    private fun bill(
        id: Long,
        cat: BillCategory,
        inst: String,
        cents: Long,
        dueDate: LocalDate?,
        billMonth: String = "2026-11",
        isPaid: Boolean = false
    ) = SmsBill(
        id = id,
        dedupKey = "b_$id",
        smsId = id,
        smsDate = LocalDate.of(2026, 11, 18).atStartOfDay(zone).toInstant().toEpochMilli(),
        category = cat,
        institution = inst,
        cardLast4 = null,
        amountCents = cents,
        minPayCents = null,
        dueDate = dueDate,
        billMonth = billMonth,
        isPaid = isPaid,
        linkedAlarmId = null,
        rawSnippet = "$inst 账单",
        updatedAt = 0L
    )

    @Test
    fun `computeCashflowAndUnbilled buckets upcoming bills and sums unbilled spend since statement day`() {
        val today = LocalDate.of(2026, 11, 28)
        val bills = listOf(
            bill(1, BillCategory.CREDIT_CARD, "中信银行", 45169, LocalDate.of(2026, 12, 3)), // within 7d
            bill(2, BillCategory.CREDIT_CARD, "农业银行", 15718, LocalDate.of(2026, 12, 10)), // 8..14d
            bill(3, BillCategory.LOAN, "浙江农信", 204910, LocalDate.of(2026, 12, 20)) // 15..30d
        )
        val abcProfile = CreditCardProfile(bankName = "农业银行", cardLast4 = "6895", statementDay = 19, dueDay = 12, graceDays = 25)
        val advice = CreditCardCycleCalculator.computeAdvice(abcProfile, today)
        val txs = listOf(
            tx(1, "农业银行", 5000, LocalDate.of(2026, 11, 18)), // BEFORE Nov 19 statement -> already billed
            tx(2, "农业银行", 12000, LocalDate.of(2026, 11, 20)), // AFTER Nov 19 -> unbilled
            tx(3, "农业银行", 30000, LocalDate.of(2026, 11, 27)) // AFTER Nov 19 -> unbilled
        )

        val result = FinanceAnalyticsEngine.computeCashflowAndUnbilled(bills, txs, listOf(advice), today, zone)
        assertEquals(3, result.buckets.size)
        assertEquals(45169L + 15718L + 204910L, result.total30dCnyCents)
        assertEquals(1, result.unbilledCards.size)
        assertEquals(42000L, result.unbilledTotalCents)
        assertEquals(2, result.unbilledCards.first().txCount)
    }

    @Test
    fun `computeAllInBreakdown separates flexible credit cards from fixed loan and utility bills`() {
        val today = LocalDate.of(2026, 11, 28)
        val bills = listOf(
            bill(1, BillCategory.CREDIT_CARD, "中信银行", 100000, LocalDate.of(2026, 12, 6), "2026-11"),
            bill(2, BillCategory.LOAN, "浙江农信", 204910, LocalDate.of(2026, 11, 20), "2026-11", isPaid = true),
            bill(3, BillCategory.UTILITY, "华润燃气", 1380, LocalDate.of(2026, 12, 15), "2026-11")
        )
        val breakdown = FinanceAnalyticsEngine.computeAllInBreakdown(bills, "2026-11", today)
        assertEquals(100000L, breakdown.flexibleCents)
        assertEquals(206290L, breakdown.fixedCents)
        assertEquals(306290L, breakdown.totalCnyCents)
        assertEquals(AllInSpendGroup.LOAN, breakdown.rows.first().group)
    }

    @Test
    fun `computeCoverageDiagnosis detects bill-only banks and computes smart merged total`() {
        val spend = listOf(tx(1, "农业银行", 271432, LocalDate.of(2026, 11, 10)))
        val summaries = listOf(
            tx(2, "农业银行", 15718, LocalDate.of(2026, 11, 18), type = SmsTxType.BILL_SUMMARY),
            tx(3, "中信银行", 45169, LocalDate.of(2026, 11, 18), type = SmsTxType.BILL_SUMMARY),
            tx(4, "浙商银行", 70848, LocalDate.of(2026, 11, 18), type = SmsTxType.BILL_SUMMARY)
        )
        val diag = FinanceAnalyticsEngine.computeCoverageDiagnosis(spend, summaries, "2026-11")
        assertTrue(diag.hasGap)
        assertEquals(listOf("中信银行", "浙商银行"), diag.billOnlyBanks)
        assertEquals(271432L + 45169L + 70848L, diag.smartMergedTotalCents)
    }

    @Test
    fun `computeBudgetPace classifies healthy, fast pace, and over budget`() {
        val midMonth = LocalDate.of(2026, 11, 15) // 50% elapsed
        val healthy = FinanceAnalyticsEngine.computeBudgetPace(500_000, 200_000, "2026-11", midMonth)
        assertEquals(BudgetHealth.HEALTHY, healthy.health)

        val fast = FinanceAnalyticsEngine.computeBudgetPace(500_000, 400_000, "2026-11", midMonth) // 80% > 50+15
        assertEquals(BudgetHealth.FAST_PACE, fast.health)

        val over = FinanceAnalyticsEngine.computeBudgetPace(500_000, 550_000, "2026-11", midMonth)
        assertEquals(BudgetHealth.OVER_BUDGET, over.health)
    }

    @Test
    fun `classifySpendScene and searchFinanceRecords aggregate accurately`() {
        val txs = listOf(
            tx(1, "农业银行", 8500, LocalDate.of(2026, 11, 20), merchant = "扣收ETC费用"),
            tx(2, "宁波银行", 620000, LocalDate.of(2026, 11, 21), merchant = "支付宝"),
            tx(3, "农业银行", 3500, LocalDate.of(2026, 11, 22), merchant = "瑞幸咖啡")
        )
        assertEquals(SpendSceneCategory.TRANSPORT, FinanceAnalyticsEngine.classifySpendScene(txs[0]))
        assertEquals(SpendSceneCategory.PAYMENT_CHANNEL, FinanceAnalyticsEngine.classifySpendScene(txs[1]))
        assertEquals(SpendSceneCategory.DINING, FinanceAnalyticsEngine.classifySpendScene(txs[2]))

        val etcSearch = FinanceAnalyticsEngine.searchFinanceRecords("ETC", txs, emptyList())
        assertEquals(1, etcSearch.matchedTxs.size)
        assertEquals(8500L, etcSearch.matchedTxTotalCents)

        val largeSearch = FinanceAnalyticsEngine.searchFinanceRecords(">1000", txs, emptyList())
        assertEquals(1, largeSearch.matchedTxs.size)
        assertEquals(620000L, largeSearch.matchedTxTotalCents)
    }
}
