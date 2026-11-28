package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.FinanceDataSource
import com.smartclock.domain.model.SmsTxType
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmailFinanceParserTest {

    private val zone: ZoneId = ZoneId.of("Asia/Shanghai")

    private fun millis(year: Int, month: Int, day: Int, hour: Int = 10, minute: Int = 0): Long =
        LocalDateTime.of(year, month, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun parsesEnglishDomainRenewalAndMembershipRenewalEmails() {
        val domainEmail = RawEmailMessage(
            uid = 101L,
            fromAddress = "support@namecheap.com",
            fromName = "Namecheap",
            subject = "Action Required: Your domain clock-demo.com expires on Dec 15, 2026",
            htmlBody = "<html><body><p>Your domain <b>clock-demo.com</b> will expire on Dec 15, 2026. Renewal price is $12.98. Please renew before expiration.</p></body></html>",
            textBody = null,
            dateMillis = millis(2026, 11, 25)
        )
        val openaiRenewal = RawEmailMessage(
            uid = 102L,
            fromAddress = "billing@openai.com",
            fromName = "OpenAI",
            subject = "Upcoming renewal for your ChatGPT Plus subscription",
            htmlBody = "<html><body><p>Your ChatGPT Plus subscription will automatically renew on 2026-12-10 for US$20.00.</p></body></html>",
            textBody = null,
            dateMillis = millis(2026, 11, 28)
        )
        val relativeExpiry = RawEmailMessage(
            uid = 103L,
            fromAddress = "billing@cloudflare.com",
            fromName = "Cloudflare",
            subject = "Domain renewal notice for mysite.dev",
            htmlBody = "<html><body><p>Your domain mysite.dev expires in 7 days. Renewal amount: $14.00.</p></body></html>",
            textBody = null,
            dateMillis = millis(2026, 11, 28)
        )
        val paidReceipt = RawEmailMessage(
            uid = 104L,
            fromAddress = "billing@github.com",
            fromName = "GitHub",
            subject = "Receipt from GitHub",
            htmlBody = "<html><body><p>Thank you for your payment of $10.00. Your payment was successful.</p></body></html>",
            textBody = null,
            dateMillis = millis(2026, 11, 28)
        )
        val promoEmail = RawEmailMessage(
            uid = 105L,
            fromAddress = "marketing@shop.com",
            fromName = "Shop",
            subject = "Black Friday 50% OFF Flash Sale!",
            htmlBody = "<html><body><p>Get 50% off before Dec 1, 2026!</p></body></html>",
            textBody = null,
            dateMillis = millis(2026, 11, 28)
        )

        val result = EmailFinanceParser.extractBatch(
            listOf(domainEmail, openaiRenewal, relativeExpiry, paidReceipt, promoEmail),
            zone
        )

        assertEquals(3, result.bills.size)
        assertEquals(1, result.repayments.size) // GitHub receipt treated as paid signal, NOT unpaid bill

        val domainBill = result.bills.first { it.institution == "Namecheap" }
        assertEquals(BillCategory.DOMAIN_CLOUD, domainBill.category)
        assertEquals("clock-demo.com", domainBill.itemTitle)
        assertEquals("USD", domainBill.currency)
        assertEquals(1298L, domainBill.amountCents)
        assertEquals(LocalDate.of(2026, 12, 15), domainBill.dueDate)
        assertEquals(FinanceDataSource.EMAIL, domainBill.source)

        val openaiBill = result.bills.first { it.institution == "OpenAI" }
        assertEquals(BillCategory.MEMBERSHIP, openaiBill.category)
        assertEquals("ChatGPT Plus", openaiBill.itemTitle)
        assertEquals("USD", openaiBill.currency)
        assertEquals(2000L, openaiBill.amountCents)
        assertEquals(LocalDate.of(2026, 12, 10), openaiBill.dueDate)

        val cfBill = result.bills.first { it.institution == "Cloudflare" }
        assertEquals(BillCategory.DOMAIN_CLOUD, cfBill.category)
        assertEquals(LocalDate.of(2026, 12, 5), cfBill.dueDate)
    }

    @Test
    fun parsesChineseBankHtmlCreditCardStatementAndItemizedTransactions() {
        val html = """
            <html><body>
              <h2>中国农业银行信用卡2026年11月电子账单</h2>
              <p>尾号6895 本期应还款额：人民币 312.50 元，最低还款额：31.25 元，到期还款日：2026-12-12</p>
              <table>
                <tr><th>交易日</th><th>记账日</th><th>商户名称</th><th>人民币金额</th></tr>
                <tr><td>2026-11-10</td><td>2026-11-11</td><td>星巴克咖啡</td><td>38.50</td></tr>
                <tr><td>2026-11-15</td><td>2026-11-16</td><td>山姆会员商店</td><td>274.00</td></tr>
                <tr><td>2026-11-08</td><td>2026-11-08</td><td>支付宝自动还款</td><td>-147.52</td></tr>
              </table>
            </body></html>
        """.trimIndent()

        val email = RawEmailMessage(
            uid = 201L,
            fromAddress = "e-statement@abchina.com",
            fromName = "中国农业银行信用卡中心",
            subject = "中国农业银行信用卡2026年11月电子账单",
            htmlBody = html,
            textBody = null,
            dateMillis = millis(2026, 11, 20)
        )

        val result = EmailFinanceParser.extractBatch(listOf(email), zone)
        assertEquals(1, result.bills.size)
        val bill = result.bills.first()
        assertEquals("农业银行", bill.institution)
        assertEquals("6895", bill.cardLast4)
        assertEquals(31250L, bill.amountCents)
        assertEquals(3125L, bill.minPayCents)
        assertEquals(LocalDate.of(2026, 12, 12), bill.dueDate)

        val spends = result.transactions.filter { it.txType == SmsTxType.SPEND }
        assertEquals(2, spends.size)
        assertTrue(spends.any { it.merchant == "星巴克咖啡" && it.amountCents == 3850L })
        assertTrue(spends.any { it.merchant == "山姆会员商店" && it.amountCents == 27400L })

        assertEquals(1, result.repayments.size)
        assertEquals(14752L, result.repayments.first().amountCents)
        assertFalse(EmailFinanceParser.isCandidateHeader("promo@shop.com", "Shop", "Black Friday 50% OFF"))
        assertFalse(EmailFinanceParser.isCandidateHeader("sc-noreply@google.com", "Google Search Console", "New indexing issue detected for imagetolocation.com"))

        // OAuth account-data sharing notice must NEVER be parsed as a subscription bill
        val oauthEmail = RawEmailMessage(
            uid = 202L,
            fromAddress = "no-reply@accounts.google.com",
            fromName = "Google",
            subject = "You shared some Google Account data with imagetolocation.com",
            htmlBody = "<html><body><p>You shared some Google Account data with imagetolocation.com. Keep track of your third-party apps.</p></body></html>",
            textBody = null,
            dateMillis = millis(2026, 11, 28)
        )
        val oauthResult = EmailFinanceParser.extractBatch(listOf(oauthEmail), zone)
        assertEquals(0, oauthResult.bills.size)
    }
}
