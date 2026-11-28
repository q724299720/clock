package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.FinanceDataSource
import com.smartclock.domain.model.SmsBill
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class CreditCardCycleCalculatorTest {

    @Test
    fun `extractStatementDayFromText handles full date, month-day, and monthly phrasing`() {
        assertEquals(17, CreditCardCycleCalculator.extractStatementDayFromText("中信银行电子账单 账单日：2026年11月17日 到期还款日：2026年12月06日"))
        assertEquals(8, CreditCardCycleCalculator.extractStatementDayFromText("Statement Date: 2026/11/08"))
        assertEquals(5, CreditCardCycleCalculator.extractStatementDayFromText("账单日 11月5日"))
        assertEquals(22, CreditCardCycleCalculator.extractStatementDayFromText("每月22日为您的账单日"))
        assertEquals(12, CreditCardCycleCalculator.extractStatementDayFromText("结账日：12号"))
    }

    @Test
    fun `rankForToday strictly ranks shortest days since statement first and avoids today statement day`() {
        val today = LocalDate.of(2026, 11, 28)
        val profiles = listOf(
            // Statement day 28 = TODAY (0 days ago) -> risks posting in current cycle, should NOT be #1
            CreditCardProfile(bankName = "招商银行", statementDay = 28, dueDay = 16, graceDays = 18),
            // Statement day 27 = 1 day ago -> STRICT #1 even if graceDays is smaller than 25
            CreditCardProfile(bankName = "宁波银行", statementDay = 27, dueDay = 15, graceDays = 18),
            // Statement day 25 = 3 days ago (even though ABC has 25-day grace period!)
            CreditCardProfile(bankName = "农业银行", statementDay = 25, dueDay = 20, graceDays = 25),
            // Statement day 1 = 27 days ago -> shortest remaining cycle
            CreditCardProfile(bankName = "浙商银行", statementDay = 1, dueDay = 21, graceDays = 20)
        )

        val rankedByShortest = CreditCardCycleCalculator.rankForToday(
            profiles = profiles,
            today = today,
            sortMode = CardCycleSortMode.SHORTEST_SINCE_STATEMENT
        )
        assertEquals(listOf("宁波银行", "农业银行", "浙商银行", "招商银行"), rankedByShortest.map { it.bankName })
        assertEquals(1, rankedByShortest[0].daysSinceStatement)
        assertFalse(rankedByShortest[0].isStatementDayToday)
        assertTrue(rankedByShortest.last().isStatementDayToday)
        assertEquals(0, rankedByShortest.last().daysSinceStatement)

        // When toggled to LONGEST_GRACE_PERIOD, 农业银行 (53 days: Nov 28 -> Jan 20) beats 宁波银行 (48 days: Nov 28 -> Jan 15)
        val rankedByGrace = CreditCardCycleCalculator.rankForToday(
            profiles = profiles,
            today = today,
            sortMode = CardCycleSortMode.LONGEST_GRACE_PERIOD
        )
        assertEquals("农业银行", rankedByGrace[0].bankName)
        assertEquals(53, rankedByGrace[0].estimatedGracePeriodDays)
        assertEquals("宁波银行", rankedByGrace[1].bankName)
        assertEquals(48, rankedByGrace[1].estimatedGracePeriodDays)
    }

    @Test
    fun `computeAdvice handles cross-year and month-end 31st clamping in February`() {
        val feb10 = LocalDate.of(2026, 2, 10)
        val profile = CreditCardProfile(bankName = "工商银行", statementDay = 31, dueDay = 25, graceDays = 25)
        val advice = CreditCardCycleCalculator.computeAdvice(profile, feb10)

        assertEquals(LocalDate.of(2026, 1, 31), advice.lastStatementDate)
        assertEquals(LocalDate.of(2026, 2, 28), advice.nextStatementDate)
        assertEquals(10, advice.daysSinceStatement)
        assertEquals(LocalDate.of(2026, 3, 25), advice.estimatedDueDate)
        assertEquals(43, advice.estimatedGracePeriodDays)
    }

    @Test
    fun `inferProfilesFromBills preserves manual calibration and infers uncalibrated banks`() {
        val zone = ZoneId.of("Asia/Shanghai")
        val bills = listOf(
            SmsBill(
                id = 1L,
                dedupKey = "k1",
                smsId = 1L,
                smsDate = LocalDate.of(2026, 11, 18).atStartOfDay(zone).toInstant().toEpochMilli(),
                category = BillCategory.CREDIT_CARD,
                institution = "中信银行",
                cardLast4 = "1234",
                amountCents = 45169L,
                minPayCents = 2258L,
                dueDate = LocalDate.of(2026, 12, 6),
                billMonth = "2026-11",
                isPaid = false,
                linkedAlarmId = null,
                rawSnippet = "中信银行电子账单 账单日 2026-11-17 应还451.69元",
                updatedAt = 0L,
                source = FinanceDataSource.EMAIL
            ),
            SmsBill(
                id = 2L,
                dedupKey = "k2",
                smsId = 2L,
                smsDate = LocalDate.of(2026, 11, 18).atStartOfDay(zone).toInstant().toEpochMilli(),
                category = BillCategory.CREDIT_CARD,
                institution = "农业银行",
                cardLast4 = "6895",
                amountCents = 15718L,
                minPayCents = 1572L,
                dueDate = LocalDate.of(2026, 12, 12),
                billMonth = "2026-11",
                isPaid = false,
                linkedAlarmId = null,
                rawSnippet = "农业银行11月账单157.18元，到期还款日12月12日",
                updatedAt = 0L,
                source = FinanceDataSource.SMS
            )
        )
        val existingManual = listOf(
            CreditCardProfile(
                bankName = "农业银行",
                cardLast4 = "6895",
                statementDay = 18,
                dueDay = 12,
                graceDays = 25,
                isManual = true
            )
        )

        val inferred = CreditCardCycleCalculator.inferProfilesFromBills(
            bills = bills,
            existingProfiles = existingManual,
            zoneId = zone
        ).associateBy { it.bankName }

        // Manual profile untouched
        assertEquals(18, inferred["农业银行"]?.statementDay)
        assertTrue(inferred["农业银行"]?.isManual == true)
        // Explicit statement day extracted for 中信银行
        assertEquals(17, inferred["中信银行"]?.statementDay)
        assertEquals(6, inferred["中信银行"]?.dueDay)
        assertFalse(inferred["中信银行"]?.isManual == true)
    }
}
