package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.SmsTxType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SmsFinanceParserTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 10, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun parsesAbcCreditCardBillAndLaterRemainingReminderAndPaidOff() {
        val billSms = RawSmsMessage(
            id = 1L,
            address = "95599",
            body = "【中国农业银行】您尾号6895的信用卡11月账单人民币应还款额157.18元，最低还款额15.72元，到期还款日12月12日。",
            dateMillis = millis(2026, 11, 20)
        )
        val reminderSms = RawSmsMessage(
            id = 2L,
            address = "95599",
            body = "【中国农业银行】12月12日是您尾号6895信用卡到期还款日，截至08日本期人民币您还需还款147.52元。",
            dateMillis = millis(2026, 12, 9)
        )
        val paidSms = RawSmsMessage(
            id = 3L,
            address = "95599",
            body = "【中国农业银行】您尾号6895的信用卡还款人民币147.52元，入账后本期账单已还清。",
            dateMillis = millis(2026, 12, 10)
        )

        val beforePaid = SmsFinanceParser.parseBatch(listOf(billSms, reminderSms), zone)
        assertEquals(1, beforePaid.bills.size)
        val bill = beforePaid.bills.first()
        assertEquals("农业银行", bill.institution)
        assertEquals("6895", bill.cardLast4)
        assertEquals(14752L, bill.amountCents)
        assertEquals(1572L, bill.minPayCents)
        assertEquals(LocalDate.of(2026, 12, 12), bill.dueDate)
        assertEquals("2026-11", bill.billMonth)
        assertFalse(bill.isPaid)

        // Bill summary transaction keeps full statement amount (157.18)
        val summaryTxs = beforePaid.transactions.filter { it.txType == SmsTxType.BILL_SUMMARY }
        assertEquals(1, summaryTxs.size)
        assertEquals(15718L, summaryTxs.first().amountCents)

        // After paid-off SMS arrives, bill is automatically reconciled as paid
        val afterPaid = SmsFinanceParser.parseBatch(listOf(billSms, reminderSms, paidSms), zone)
        assertEquals(1, afterPaid.bills.size)
        assertTrue(afterPaid.bills.first().isPaid)
    }

    @Test
    fun parsesMultipleBanksCreditCardBillsWithYearRollover() {
        val messages = listOf(
            RawSmsMessage(
                id = 10L,
                address = "95574",
                body = "【宁波银行】您尾号0103信用卡本期账单未还金额人民币账户6837.73元，最低还款额剩余未还283.46元，请在11月22日前及时还款。",
                dateMillis = millis(2026, 11, 15)
            ),
            RawSmsMessage(
                id = 11L,
                address = "95527",
                body = "【浙商银行】您尾号0726信用卡账户本期账单708.48元，到期还款日12月7日。",
                dateMillis = millis(2026, 11, 20)
            ),
            RawSmsMessage(
                id = 12L,
                address = "95595",
                body = "[光大银行]12月账单：您的小米联名信用卡钛金卡账单金额3345.00元，到期还款日01月20日。",
                dateMillis = millis(2026, 12, 26)
            ),
            RawSmsMessage(
                id = 13L,
                address = "95577",
                body = "【华夏信用卡】您的标准信用卡账户9月账单：人民币200.00元、美元0.00元；到期还款日10月11日。",
                dateMillis = millis(2026, 9, 25)
            ),
            RawSmsMessage(
                id = 14L,
                address = "95566",
                body = "【账单提醒】您10月的信用卡账单全部应还款额为3,532.00元人民币，请您在到期还款日11月13日前还款【中国银行】",
                dateMillis = millis(2026, 10, 26)
            )
        )

        val result = SmsFinanceParser.parseBatch(messages, zone)
        assertEquals(5, result.bills.size)

        val ningbo = result.bills.first { it.institution == "宁波银行" }
        assertEquals(683773L, ningbo.amountCents)
        assertEquals(LocalDate.of(2026, 11, 22), ningbo.dueDate)

        val zheshang = result.bills.first { it.institution == "浙商银行" }
        assertEquals(70848L, zheshang.amountCents)
        assertEquals(LocalDate.of(2026, 12, 7), zheshang.dueDate)

        val ceb = result.bills.first { it.institution == "光大银行" }
        assertEquals(334500L, ceb.amountCents)
        assertEquals(LocalDate.of(2027, 1, 20), ceb.dueDate)
        assertEquals("2026-12", ceb.billMonth)

        val huaxia = result.bills.first { it.institution == "华夏银行" }
        assertEquals(20000L, huaxia.amountCents)
        assertEquals(LocalDate.of(2026, 10, 11), huaxia.dueDate)

        val boc = result.bills.first { it.institution == "中国银行" }
        assertEquals(353200L, boc.amountCents)
        assertEquals(LocalDate.of(2026, 11, 13), boc.dueDate)
    }

    @Test
    fun parsesLoansUtilitiesTelecomAndCloudBills() {
        val messages = listOf(
            RawSmsMessage(
                id = 20L,
                address = "96596",
                body = "【仙居农商银行】您的借款合同本期应付利息预计为2049.10元，请于11月20日当天17:00前在尾号为2356的账户中存入足额资金。",
                dateMillis = millis(2026, 11, 15)
            ),
            RawSmsMessage(
                id = 21L,
                address = "106900",
                body = "【花呗】本月还款日12月20日，账单22.12元。",
                dateMillis = millis(2026, 12, 10)
            ),
            RawSmsMessage(
                id = 22L,
                address = "106901",
                body = "【京东金融】（还款提醒）您本期白条应还75.46元，7月28日前还清。",
                dateMillis = millis(2026, 7, 24)
            ),
            RawSmsMessage(
                id = 23L,
                address = "106902",
                body = "【永安水务】水费：29.52元，请于本月18前交清。",
                dateMillis = millis(2026, 11, 10)
            ),
            RawSmsMessage(
                id = 24L,
                address = "106903",
                body = "【华润燃气】天然气11月消费金额41.72元，截止本月共欠费13.80元，请于2026年12月15日前尽快结清费用。",
                dateMillis = millis(2026, 11, 25)
            ),
            RawSmsMessage(
                id = 25L,
                address = "95598",
                body = "【智能交费提醒】【浙江电力】截至11月15日，您的可用余额为15.84元(已低于提醒金额20元)，请及时充值交费。",
                dateMillis = millis(2026, 11, 15)
            ),
            RawSmsMessage(
                id = 26L,
                address = "10001",
                body = "【中国电信】您的号码已欠费0.77元，请及时充值交费。",
                dateMillis = millis(2026, 11, 18)
            ),
            RawSmsMessage(
                id = 27L,
                address = "106904",
                body = "【腾讯云】您的云服务器将于 2026-08-01 到期，请及时续费。",
                dateMillis = millis(2026, 7, 20)
            )
        )

        val result = SmsFinanceParser.parseBatch(messages, zone)
        assertEquals(8, result.bills.size)

        val loan = result.bills.first { it.institution == "仙居农商银行" }
        assertEquals(BillCategory.LOAN, loan.category)
        assertEquals(204910L, loan.amountCents)
        assertEquals(LocalDate.of(2026, 11, 20), loan.dueDate)

        val baitiao = result.bills.first { it.institution == "京东白条" }
        assertFalse(baitiao.isPaid)
        assertEquals(7546L, baitiao.amountCents)
        assertEquals(LocalDate.of(2026, 7, 28), baitiao.dueDate)

        val water = result.bills.first { it.institution == "永安水务" }
        assertEquals(BillCategory.UTILITY, water.category)
        assertEquals(2952L, water.amountCents)
        assertEquals(LocalDate.of(2026, 11, 18), water.dueDate)

        val gas = result.bills.first { it.institution == "华润燃气" }
        assertEquals(1380L, gas.amountCents)
        assertEquals(LocalDate.of(2026, 12, 15), gas.dueDate)

        val power = result.bills.first { it.institution == "国家电网" }
        assertEquals(BillCategory.UTILITY, power.category)
        assertNull(power.dueDate)
        assertEquals(1584L, power.amountCents)

        val telecom = result.bills.first { it.institution == "中国电信" }
        assertEquals(BillCategory.TELECOM, telecom.category)
        assertEquals(77L, telecom.amountCents)

        val cloud = result.bills.first { it.institution == "腾讯云" }
        assertEquals(BillCategory.SUBSCRIPTION, cloud.category)
        assertEquals(LocalDate.of(2026, 8, 1), cloud.dueDate)
    }

    @Test
    fun parsesCreditCardSpendAndDeduplicatesEtcAndRejectsNoiseAndFailedTx() {
        val messages = listOf(
            RawSmsMessage(
                id = 30L,
                address = "95599",
                body = "【中国农业银行】您尾号6895信用卡11月28日9:11消费99.50元。",
                dateMillis = millis(2026, 11, 28, 9, 11)
            ),
            RawSmsMessage(
                id = 31L,
                address = "95599",
                body = "【中国农业银行】您尾号6895信用卡11月28日10:01扣收ETC费用4.00元。",
                dateMillis = millis(2026, 11, 28, 10, 1)
            ),
            // Duplicate ETC alert 1 minute later
            RawSmsMessage(
                id = 32L,
                address = "95599",
                body = "【中国农业银行】您尾号6895信用卡扣收ETC费用4.00元。",
                dateMillis = millis(2026, 11, 28, 10, 2)
            ),
            RawSmsMessage(
                id = 33L,
                address = "95574",
                body = "【宁波银行】您尾号0103信用卡消费1558.43元。",
                dateMillis = millis(2026, 11, 20, 14, 20)
            ),
            RawSmsMessage(
                id = 34L,
                address = "95511",
                body = "【平安银行】您尾号0763信用卡17日11:32消费RMB3861.00。",
                dateMillis = millis(2026, 11, 17, 11, 32)
            ),
            RawSmsMessage(
                id = 35L,
                address = "95527",
                body = "【浙商银行】您尾号0726信用卡于8月30日20时14分消费人民币319.49元。",
                dateMillis = millis(2026, 8, 30, 20, 14)
            ),
            // Noise / spam / failed tx / debit card — all MUST be ignored!
            RawSmsMessage(
                id = 36L,
                address = "95566",
                body = "【中国银行】您尾号1234信用卡消费88.00元因卡片过期导致交易失败。",
                dateMillis = millis(2026, 11, 21)
            ),
            RawSmsMessage(
                id = 37L,
                address = "106909",
                body = "【乐刷支付】特邀您领取消费满100立减50元，授信298000元，退订回T。",
                dateMillis = millis(2026, 11, 22)
            ),
            RawSmsMessage(
                id = 38L,
                address = "95599",
                body = "【中国农业银行】您尾号1122储蓄卡11月22日消费120.00元，余额5000.00元。",
                dateMillis = millis(2026, 11, 22)
            ),
            RawSmsMessage(
                id = 39L,
                address = "95555",
                body = "【招商银行】您的验证码为884210，切勿泄露他人。",
                dateMillis = millis(2026, 11, 22)
            )
        )

        val result = SmsFinanceParser.parseBatch(messages, zone)
        assertEquals(0, result.bills.size)
        val spends = result.transactions.filter { it.txType == SmsTxType.SPEND }
        assertEquals(5, spends.size)

        val abcTotal = spends.filter { it.bankName == "农业银行" }.sumOf { it.amountCents }
        assertEquals(10350L, abcTotal) // 99.50 + 4.00 (deduped)
        assertEquals(2, spends.count { it.bankName == "农业银行" })

        val pingAn = spends.firstOrNull { it.bankName == "平安银行" }
        assertNotNull(pingAn)
        assertEquals(386100L, pingAn?.amountCents)
    }
}
