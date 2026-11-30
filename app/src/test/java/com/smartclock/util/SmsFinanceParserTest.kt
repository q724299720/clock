package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.FinanceDataSource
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
            body = "【中国农业银行】您尾号6895的信用卡12月10日21:00存款147.52元,入账后可用余额9842.82元，11月账单已还清。",
            dateMillis = millis(2026, 12, 10)
        )

        val beforePaid = SmsFinanceParser.parseBatch(listOf(billSms, reminderSms), zone)
        assertEquals(1, beforePaid.bills.size)
        val bill = beforePaid.bills.first()
        assertEquals("农业银行", bill.institution)
        assertEquals("6895", bill.cardLast4)
        assertEquals(15718L, bill.amountCents)
        assertEquals(966L, bill.paidCents) // 157.18 - 147.52
        assertEquals(1572L, bill.minPayCents)
        assertEquals(LocalDate.of(2026, 12, 12), bill.dueDate)
        assertEquals("2026-11", bill.billMonth)
        assertFalse(bill.isPaid)

        val summaryTxs = beforePaid.transactions.filter { it.txType == SmsTxType.BILL_SUMMARY }
        assertEquals(1, summaryTxs.size)
        assertEquals(15718L, summaryTxs.first().amountCents)

        val afterPaid = SmsFinanceParser.parseBatch(listOf(billSms, reminderSms, paidSms), zone)
        assertEquals(1, afterPaid.bills.size)
        assertTrue(afterPaid.bills.first().isPaid)
        assertEquals("已还清短信", afterPaid.bills.first().paidReason)
    }

    @Test
    fun reconcilesRuralBankAutoInterestDeductionAsPaid() {
        val remindSms = RawSmsMessage(
            id = 100L,
            address = "1065752521296596",
            body = "【浙江农信】某农商银行温馨提醒：您的借款合同9000000000000001本期应付利息预计为2049.10元(实际金额以系统扣收为准)，请于11月20日当天17:00前在尾号为2356的账户中存入足额资金。",
            dateMillis = millis(2026, 11, 13, 8, 31)
        )
        val deductSms = RawSmsMessage(
            id = 101L,
            address = "1065752521296596",
            body = "【浙江农信】某农商银行：您2356账户21日01:10自动收利息支出2049.10，可用余额642.95。",
            dateMillis = millis(2026, 11, 21, 8, 0)
        )

        val result = SmsFinanceParser.parseBatch(listOf(remindSms, deductSms), zone)
        assertEquals(1, result.bills.size)
        val bill = result.bills.first()
        assertEquals("浙江农信", bill.institution)
        assertEquals("2356", bill.cardLast4)
        assertTrue(bill.isPaid)
        assertEquals(204910L, bill.paidCents)
        assertEquals("自动扣款核销", bill.paidReason)
    }

    @Test
    fun reconcilesNingboPartialAndMultiInstallmentRepaymentAndCapturesSpendWithFooter() {
        val billSms = RawSmsMessage(
            id = 200L,
            address = "106902895574",
            body = "【宁波银行】您尾号0103信用卡，本期应还人民币6899.23元，最低还款额344.96元，到期还款日11月22日。",
            dateMillis = millis(2026, 11, 8, 13, 8)
        )
        val unpaidReminderSms = RawSmsMessage(
            id = 201L,
            address = "106902895574",
            body = "【宁波银行】您尾号0103信用卡本期账单未还金额人民币账户6837.73元，最低还款额剩余未还283.46元，请在11月22日前及时还款。",
            dateMillis = millis(2026, 11, 21, 10, 4)
        )
        val partialRepaySms = RawSmsMessage(
            id = 202L,
            address = "106902895574",
            body = "【宁波银行】您尾号0103的信用卡还款人民币6800.00元，本期人民币账单仍有37.73元未还清。",
            dateMillis = millis(2026, 11, 22, 14, 25)
        )
        val finalRepaySms = RawSmsMessage(
            id = 203L,
            address = "106902895574",
            body = "【宁波银行】您尾号0103的信用卡还款人民币37.73元。",
            dateMillis = millis(2026, 11, 22, 16, 0)
        )
        val spendWithFooter = RawSmsMessage(
            id = 204L,
            address = "106902895574",
            body = "【宁波银行】您尾号0103信用卡消费1558.43元。消费当日回复XF1201031558.43可申请12期分期。关注微信公众号“宁波银行信用卡”，查账还款更方便。",
            dateMillis = millis(2026, 11, 21, 18, 44)
        )

        // After partial repayment: still unpaid, remaining = 37.73
        val partialResult = SmsFinanceParser.parseBatch(
            listOf(billSms, unpaidReminderSms, partialRepaySms, spendWithFooter),
            zone
        )
        val partialBill = partialResult.bills.first()
        assertFalse(partialBill.isPaid)
        assertEquals(3773L, partialBill.amountCents - partialBill.paidCents)

        // Ningbo spend MUST be captured despite "查账还款更方便" footer!
        val ningboSpends = partialResult.transactions.filter { it.txType == SmsTxType.SPEND && it.bankName == "宁波银行" }
        assertEquals(1, ningboSpends.size)
        assertEquals(155843L, ningboSpends.first().amountCents)

        // After second repayment covering remaining 37.73: automatically marked PAID!
        val fullResult = SmsFinanceParser.parseBatch(
            listOf(billSms, unpaidReminderSms, partialRepaySms, finalRepaySms),
            zone
        )
        assertTrue(fullResult.bills.first().isPaid)

        // Real-world case: 2 minutes later ABC debit account 5772 pays exact remaining -37.73 via Alipay!
        val abcTailDebit = RawSmsMessage(
            id = 205L,
            address = "95599",
            body = "【中国农业银行】您尾号5772账户11月22日14:27向张三完成支付宝交易人民币-37.73，余额3139.18，详见掌银。",
            dateMillis = millis(2026, 11, 22, 14, 27)
        )
        val abcTailResult = SmsFinanceParser.parseBatch(
            listOf(billSms, unpaidReminderSms, partialRepaySms, abcTailDebit),
            zone
        )
        assertTrue(abcTailResult.bills.first().isPaid)
        assertEquals("多笔累计+借记卡尾款核销", abcTailResult.bills.first().paidReason)
        val trail = abcTailResult.bills.first().reconcileTrail.orEmpty()
        assertTrue(trail.contains("6,800.00"))
        assertTrue(trail.contains("37.73"))
    }

    @Test
    fun parsesCiticBillWithPromoAndReconcilesViaExactCrossBankDebit() {
        val citicBill = RawSmsMessage(
            id = 300L,
            address = "1069069895558",
            body = "【中信银行信用卡】您卡末2628Huawei Card本期账单人民币591.19元，还款日11月5日。分期限时22折！您当前可分期金额591.19元。",
            dateMillis = millis(2026, 11, 1, 11, 54)
        )
        val bocDebit = RawSmsMessage(
            id = 301L,
            address = "95566",
            body = "您的借记卡账户1579，于11月04日网上支付支取人民币591.19元,交易后余额6658.22【中国银行】",
            dateMillis = millis(2026, 11, 4, 19, 0)
        )

        val result = SmsFinanceParser.parseBatch(listOf(citicBill, bocDebit), zone)
        assertEquals(1, result.bills.size)
        val bill = result.bills.first()
        assertEquals("中信银行", bill.institution)
        assertEquals("2628", bill.cardLast4)
        assertEquals(59119L, bill.amountCents)
        assertTrue(bill.isPaid)
        assertEquals("借记卡同额支取核销", bill.paidReason)
    }

    @Test
    fun parsesCmbLoanDeductionAndUtilitiesAndRejectsNoise() {
        val messages = listOf(
            RawSmsMessage(
                id = 400L,
                address = "95555",
                body = "【招商银行】您账户3887将于2026年09月19日扣款人民币26.26。请于扣款日前存入足够资金。",
                dateMillis = millis(2026, 9, 16, 8, 38)
            ),
            RawSmsMessage(
                id = 401L,
                address = "106902",
                body = "【永安水务】水费：29.52元，请于本月18前交清。",
                dateMillis = millis(2026, 11, 10)
            ),
            RawSmsMessage(
                id = 402L,
                address = "95777",
                body = "【华润燃气】天然气11月消费金额41.72元，截止本月共欠费13.80元，请于2026年12月15日前尽快结清费用。",
                dateMillis = millis(2026, 11, 25)
            ),
            RawSmsMessage(
                id = 403L,
                address = "95598",
                body = "【智能交费提醒】【浙江电力】截至11月15日，您的可用余额为15.84元(已低于提醒金额20元)，请及时充值交费。",
                dateMillis = millis(2026, 11, 15)
            ),
            RawSmsMessage(
                id = 404L,
                address = "106909",
                body = "【乐刷支付】特邀您领取消费满100立减50元，授信298000元，退订回T。",
                dateMillis = millis(2026, 11, 22)
            ),
            RawSmsMessage(
                id = 405L,
                address = "95566",
                body = "【中国银行】您尾号1234信用卡消费88.00元因卡片过期导致交易失败。",
                dateMillis = millis(2026, 11, 21)
            )
        )

        val result = SmsFinanceParser.parseBatch(messages, zone)
        assertEquals(4, result.bills.size)
        val cmbLoan = result.bills.first { it.institution == "招商银行" }
        assertEquals(BillCategory.LOAN, cmbLoan.category)
        assertEquals("3887", cmbLoan.cardLast4)
        assertEquals(2626L, cmbLoan.amountCents)
        assertEquals(LocalDate.of(2026, 9, 19), cmbLoan.dueDate)

        val gas = result.bills.first { it.institution == "华润燃气" }
        assertEquals(1380L, gas.amountCents)
        assertEquals(LocalDate.of(2026, 12, 15), gas.dueDate)

        val power = result.bills.first { it.institution == "国家电网" }
        assertNull(power.dueDate)
        assertEquals(1584L, power.amountCents)
    }

    @Test
    fun deduplicatesEtcAndMergesSmsAndEmailSpendWithMerchantEnrichment() {
        val smsSpend = RawSmsMessage(
            id = 500L,
            address = "95599",
            body = "【中国农业银行】您尾号6895信用卡11月28日9:11消费99.50元。",
            dateMillis = millis(2026, 11, 28, 9, 11)
        )
        val smsRaw = SmsFinanceParser.extractRaw(listOf(smsSpend), zone)

        val emailTx = ParsedFinanceTx(
            dedupKey = "email_spend|农业银行|6895|2026-11-29|9950|山姆会员商店|1",
            sourceId = 9001L,
            bankName = "农业银行",
            cardLast4 = "6895",
            amountCents = 9950L,
            txTime = millis(2026, 11, 29, 12, 0),
            txMonth = "2026-11",
            txType = SmsTxType.SPEND,
            currency = "CNY",
            source = FinanceDataSource.EMAIL,
            summary = "山姆会员商店",
            merchant = "山姆会员商店"
        )

        val merged = FinanceCrossSourceMerger.mergeAndReconcile(
            smsBills = smsRaw.bills,
            smsTransactions = smsRaw.transactions,
            smsRepayments = smsRaw.repayments,
            emailTransactions = listOf(emailTx),
            zoneId = zone
        )

        assertEquals(1, merged.transactions.size)
        val tx = merged.transactions.first()
        assertEquals(FinanceDataSource.MERGED, tx.source)
        assertEquals("山姆会员商店", tx.merchant)
        assertEquals(9950L, tx.amountCents)
    }

    @Test
    fun parsesDebitSpendAndTransferWhileExcludingRepaymentsAndIncome() {
        val messages = listOf(
            // Genuine debit card consumer spend (ABC Alipay)
            RawSmsMessage(
                id = 601L,
                address = "95599",
                body = "【中国农业银行】您尾号5772账户11月25日12:10完成支付宝交易人民币-45.50，余额1189.06。",
                dateMillis = millis(2026, 11, 25, 12, 10)
            ),
            // Genuine debit card consumer spend (BOC online payment)
            RawSmsMessage(
                id = 602L,
                address = "95566",
                body = "【中国银行】您的借记卡账户1579，于11月26日网上支付支取人民币128.00元，交易后余额3200.00元。",
                dateMillis = millis(2026, 11, 26, 14, 20)
            ),
            // Genuine debit card transfer (BOC mobile banking cross-bank transfer) -> DEBIT_TRANSFER
            RawSmsMessage(
                id = 603L,
                address = "95566",
                body = "【中国银行】您的借记卡账户1579，于11月26日手机银行支取(跨行转账)人民币1000.00元，交易后余额2200.00元。",
                dateMillis = millis(2026, 11, 26, 15, 0)
            ),
            // Income / salary -> must be ignored
            RawSmsMessage(
                id = 604L,
                address = "95599",
                body = "【中国农业银行】您尾号5772账户11月25日完成工资收入人民币+12000.00，余额13189.06。",
                dateMillis = millis(2026, 11, 25, 9, 0)
            ),
            // Wealth / SMS service fee -> must be ignored
            RawSmsMessage(
                id = 605L,
                address = "95566",
                body = "【中国银行】您的借记卡账户1579，于11月26日扣收短信通知服务费支取人民币2.00元。",
                dateMillis = millis(2026, 11, 26, 8, 0)
            ),
            // Credit card bill + direct repayment + matching debit outflow on same day -> debit must NOT be double-counted!
            RawSmsMessage(
                id = 606L,
                address = "95574",
                body = "【宁波银行】您尾号0103信用卡本期账单应还款额500.00元，到期还款日11月28日。",
                dateMillis = millis(2026, 11, 10, 9, 0)
            ),
            RawSmsMessage(
                id = 607L,
                address = "95574",
                body = "【宁波银行】您尾号0103的信用卡还款人民币500.00元，本期账单已还清。",
                dateMillis = millis(2026, 11, 27, 10, 5)
            ),
            RawSmsMessage(
                id = 608L,
                address = "95599",
                body = "【中国农业银行】您尾号5772账户11月27日10:04完成支付宝交易人民币-500.00，余额689.06。",
                dateMillis = millis(2026, 11, 27, 10, 4)
            )
        )

        val result = SmsFinanceParser.parseBatch(messages, zone)
        val debitSpends = result.transactions.filter { it.txType == SmsTxType.DEBIT_SPEND }
        val debitTransfers = result.transactions.filter { it.txType == SmsTxType.DEBIT_TRANSFER }

        // Only 45.50 (ABC Alipay) and 128.00 (BOC online payment) remain; 500.00 repayment, salary, and fee are excluded!
        assertEquals(2, debitSpends.size)
        assertEquals(setOf(4550L, 12800L), debitSpends.map { it.amountCents }.toSet())
        assertEquals("支付宝", debitSpends.first { it.amountCents == 4550L }.merchant)
        assertEquals("网上支付", debitSpends.first { it.amountCents == 12800L }.merchant)

        // 1000.00 mobile transfer goes into DEBIT_TRANSFER
        assertEquals(1, debitTransfers.size)
        assertEquals(100_000L, debitTransfers.first().amountCents)
        assertEquals("跨行转账", debitTransfers.first().merchant)
    }

    @Test
    fun classifiesBocMobileCrossBankAsTransferCancelsPairedSelfTransferAndExcludesCiticPromoBillRepay() {
        val messages = listOf(
            // 1. BOC mobile banking cross-bank transfer -> DEBIT_TRANSFER, NOT DEBIT_SPEND
            RawSmsMessage(
                id = 701L,
                address = "95566",
                body = "您的借记卡账户1579，于09月24日手机银行支取(跨行支付)人民币10000.00元,交易后余额5000.00【中国银行】",
                dateMillis = millis(2026, 9, 24, 19, 2)
            ),
            // 2. ABC paired own-account self-transfer: outgoing -10.00 + incoming +10.00 within same minute -> BOTH excluded!
            RawSmsMessage(
                id = 702L,
                address = "95599",
                body = "【中国农业银行】张三于11月28日14:19向您尾号2877账户完成转账交易人民币10.00，余额100.00，详见掌银。",
                dateMillis = millis(2026, 11, 28, 14, 19)
            ),
            RawSmsMessage(
                id = 703L,
                address = "95599",
                body = "【中国农业银行】您尾号6374账户11月28日14:19向张三完成转账交易人民币-10.00，余额90.00，详见掌银。",
                dateMillis = millis(2026, 11, 28, 14, 19)
            ),
            // 3. CITIC Huawei Card real bill with promo/unsubscribe footer + matching BOC online payment 591.19
            RawSmsMessage(
                id = 704L,
                address = "10682407395558",
                body = "【中信银行信用卡】您卡末2628Huawei Card本期账单人民币591.19元，最后还款日11月05日。分期限时享4折优惠！回T退订。",
                dateMillis = millis(2026, 10, 18, 9, 21)
            ),
            RawSmsMessage(
                id = 705L,
                address = "95566",
                body = "您的借记卡账户1579，于11月04日网上支付支取人民币591.19元,交易后余额6658.22【中国银行】",
                dateMillis = millis(2026, 11, 4, 19, 0)
            )
        )

        val result = SmsFinanceParser.parseBatch(messages, zone)
        val citicBill = result.bills.firstOrNull { it.institution == "中信银行" && it.amountCents == 59119L }
        assertTrue(citicBill != null)
        assertTrue(citicBill!!.isPaid)

        val debitSpends = result.transactions.filter { it.txType == SmsTxType.DEBIT_SPEND }
        val debitTransfers = result.transactions.filter { it.txType == SmsTxType.DEBIT_TRANSFER }

        // 591.19 BOC payment reconciled CITIC bill -> dropped from DEBIT_SPEND; 10000.00 is DEBIT_TRANSFER
        assertEquals(0, debitSpends.size)
        // Only 10000.00 remains in DEBIT_TRANSFER; the paired +10/-10 self-transfer is cancelled!
        assertEquals(1, debitTransfers.size)
        assertEquals(1_000_000L, debitTransfers.first().amountCents)
        assertEquals("手机银行跨行转账", debitTransfers.first().merchant)
    }
}
