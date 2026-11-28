package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.FinanceDataSource
import com.smartclock.domain.model.SmsTxType
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToLong

data class RawEmailMessage(
    val uid: Long,
    val fromAddress: String,
    val fromName: String,
    val subject: String,
    val htmlBody: String?,
    val textBody: String?,
    val dateMillis: Long
)

data class EmailBatchParseResult(
    val bills: List<ParsedFinanceBill>,
    val transactions: List<ParsedFinanceTx>,
    val repayments: List<ParsedRepaymentEvent>,
    val scannedCount: Int
)

/**
 * Pure-local bilingual (Chinese + English) HTML email parser for:
 * - Chinese bank HTML credit-card e-statements (summary + itemized transaction table)
 * - English & Chinese domain/cloud expiry & renewal alerts (Namecheap, Cloudflare, Aliyun, Tencent Cloud, etc.)
 * - English & Chinese membership / SaaS subscription renewal alerts (OpenAI, GitHub, Apple, Claude, WPS, etc.)
 * - Paid receipts / payment confirmations (emitted as reconciliation signals instead of false unpaid bills)
 */
object EmailFinanceParser {

    private val CANDIDATE_SUBJECT_KEYWORDS = listOf(
        // Chinese
        "账单", "电子账单", "信用卡", "还款", "到期", "续费", "欠费", "扣款",
        "缴费", "水费", "电费", "燃气", "会员", "域名", "订阅", "发票", "宽带",
        // English
        "invoice", "statement", "bill", "payment due", "renewal", "renew",
        "expir", "subscription", "auto-renew", "domain", "upcoming charge",
        "upcoming payment", "past due", "overdue", "action required", "billing",
        "payment failed", "payment received", "receipt"
    )

    private val EXCLUDED_SUBJECT_KEYWORDS = listOf(
        "验证码", "登录提醒", "安全提醒", "密码重置", "快递", "物流", "招聘", "简历",
        "verification code", "verify your email", "confirm your email",
        "password reset", "sign-in", "new sign in", "security alert", "security checkup",
        "shared some google account data", "access to your google account",
        "third-party app", "connected to your account", "granted access", "account data",
        "newsletter", "digest", "webinar", "black friday", "% off", "promo code",
        "special offer", "flash sale", "tracking number", "shipped", "delivered",
        "search console", "indexing", "coverage issue", "new issue detected",
        "core web vitals", "page indexing", "sitemap", "analytics",
        "policy update", "terms of service", "privacy policy", "welcome to"
    )

    private val KNOWN_BANK_DOMAINS = mapOf(
        "abchina.com" to "农业银行",
        "nbcb.com.cn" to "宁波银行",
        "czbank.com" to "浙商银行",
        "cebbank.com" to "光大银行",
        "hxb.com.cn" to "华夏银行",
        "boc.cn" to "中国银行",
        "citicbank.com" to "中信银行",
        "ecitic.com" to "中信银行",
        "pingan.com" to "平安银行",
        "cmbc.com.cn" to "民生银行",
        "cgbchina.com.cn" to "广发银行",
        "cmbchina.com" to "招商银行",
        "icbc.com.cn" to "工商银行",
        "ccb.com" to "建设银行",
        "bankcomm.com" to "交通银行",
        "spdb.com.cn" to "浦发银行",
        "cib.com.cn" to "兴业银行",
        "psbc.com" to "邮储银行"
    )

    private val KNOWN_SERVICES = mapOf(
        "cloudflare.com" to ("Cloudflare" to BillCategory.DOMAIN_CLOUD),
        "namecheap.com" to ("Namecheap" to BillCategory.DOMAIN_CLOUD),
        "godaddy.com" to ("GoDaddy" to BillCategory.DOMAIN_CLOUD),
        "porkbun.com" to ("Porkbun" to BillCategory.DOMAIN_CLOUD),
        "namesilo.com" to ("NameSilo" to BillCategory.DOMAIN_CLOUD),
        "aliyun.com" to ("阿里云" to BillCategory.DOMAIN_CLOUD),
        "alibaba-inc.com" to ("阿里云" to BillCategory.DOMAIN_CLOUD),
        "tencent.com" to ("腾讯云" to BillCategory.DOMAIN_CLOUD),
        "qcloud.com" to ("腾讯云" to BillCategory.DOMAIN_CLOUD),
        "huaweicloud.com" to ("华为云" to BillCategory.DOMAIN_CLOUD),
        "digitalocean.com" to ("DigitalOcean" to BillCategory.DOMAIN_CLOUD),
        "vultr.com" to ("Vultr" to BillCategory.DOMAIN_CLOUD),
        "vercel.com" to ("Vercel" to BillCategory.DOMAIN_CLOUD),
        "amazonaws.com" to ("AWS" to BillCategory.DOMAIN_CLOUD),
        "openai.com" to ("OpenAI" to BillCategory.MEMBERSHIP),
        "anthropic.com" to ("Claude" to BillCategory.MEMBERSHIP),
        "github.com" to ("GitHub" to BillCategory.MEMBERSHIP),
        "cursor.sh" to ("Cursor" to BillCategory.MEMBERSHIP),
        "cursor.com" to ("Cursor" to BillCategory.MEMBERSHIP),
        "apple.com" to ("Apple 订阅" to BillCategory.MEMBERSHIP),
        "google.com" to ("Google 订阅" to BillCategory.MEMBERSHIP),
        "microsoft.com" to ("Microsoft 365" to BillCategory.MEMBERSHIP),
        "netflix.com" to ("Netflix" to BillCategory.MEMBERSHIP),
        "spotify.com" to ("Spotify" to BillCategory.MEMBERSHIP),
        "jetbrains.com" to ("JetBrains" to BillCategory.MEMBERSHIP),
        "notion.so" to ("Notion" to BillCategory.MEMBERSHIP),
        "adobe.com" to ("Adobe" to BillCategory.MEMBERSHIP),
        "wps.cn" to ("WPS 会员" to BillCategory.MEMBERSHIP),
        "bilibili.com" to ("哔哩哔哩会员" to BillCategory.MEMBERSHIP),
        "163.com" to ("网易服务" to BillCategory.MEMBERSHIP)
    )

    private val EN_MONTHS = mapOf(
        "jan" to 1, "january" to 1,
        "feb" to 2, "february" to 2,
        "mar" to 3, "march" to 3,
        "apr" to 4, "april" to 4,
        "may" to 5,
        "jun" to 6, "june" to 6,
        "jul" to 7, "july" to 7,
        "aug" to 8, "august" to 8,
        "sep" to 9, "sept" to 9, "september" to 9,
        "oct" to 10, "october" to 10,
        "nov" to 11, "november" to 11,
        "dec" to 12, "december" to 12
    )

    private val DOMAIN_NAME_REGEX = Regex(
        "\\b([a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.(?:com|cn|net|org|io|dev|app|ai|xyz|co|me|top|cc|vip|info|tech|cloud|com\\.cn))\\b",
        RegexOption.IGNORE_CASE
    )

    private val ISO_DUE_DATE_REGEX = Regex(
        "(?:到期还款日|最后还款日|还款日|到期日|到期时间|续费日|due\\s*(?:date|on|by)|expir(?:es|ing|ation)\\s*(?:date|on)?|renew(?:s|al)?\\s*(?:date|on)?|will\\s+(?:automatically\\s+)?renew\\s+on|charged\\s+on|billing\\s+date|before)[^\\n.;。；]{0,24}?(\\d{4})[年\\-/.](\\d{1,2})[月\\-/.](\\d{1,2})[日号]?",
        RegexOption.IGNORE_CASE
    )
    private val EN_MDY_DUE_REGEX = Regex(
        "(?:due\\s*(?:date|on|by)|expir(?:es|ing|ation)\\s*(?:date|on)?|renew(?:s|al)?\\s*(?:date|on)?|will\\s+(?:automatically\\s+)?renew\\s+on|charged\\s+on|billing\\s+date|on|before)[^\\n.;]{0,24}?(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t|tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\\.?\\s+(\\d{1,2})(?:st|nd|rd|th)?(?:,?\\s*(\\d{4}))?",
        RegexOption.IGNORE_CASE
    )
    private val EN_DMY_DUE_REGEX = Regex(
        "(?:due\\s*(?:date|on|by)|expir(?:es|ing|ation)\\s*(?:date|on)?|renew(?:s|al)?\\s*(?:date|on)?|will\\s+(?:automatically\\s+)?renew\\s+on|charged\\s+on|on|before)[^\\n.;]{0,24}?(\\d{1,2})(?:st|nd|rd|th)?\\s+(Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|Jun(?:e)?|Jul(?:y)?|Aug(?:ust)?|Sep(?:t|tember)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)\\.?\\s*(\\d{4})?",
        RegexOption.IGNORE_CASE
    )
    private val US_SLASH_DUE_REGEX = Regex(
        "(?:due\\s*(?:date|on|by)|expir(?:es|ing|ation)\\s*(?:date|on)?|renew(?:s|al)?\\s*(?:date|on)?|before)[^\\n.;]{0,20}?(\\d{1,2})/(\\d{1,2})/(\\d{4})",
        RegexOption.IGNORE_CASE
    )
    private val RELATIVE_DAYS_REGEX = Regex(
        "(?:expir(?:es|ing)|renew(?:s|ing)|due)\\s+in\\s+(\\d{1,3})\\s+days?|(\\d{1,3})\\s*天后(?:到期|过期|自动续费|扣费)",
        RegexOption.IGNORE_CASE
    )

    private val CURRENCY_AMOUNT_PATTERNS = listOf(
        // USD
        Regex("(?:US\\$|USD\\s*|\\$)\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE) to "USD",
        // EUR
        Regex("(?:EUR\\s*|€)\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE) to "EUR",
        // GBP
        Regex("(?:GBP\\s*|£)\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE) to "GBP",
        // HKD
        Regex("(?:HK\\$|HKD\\s*)\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)", RegexOption.IGNORE_CASE) to "HKD",
        // CNY
        Regex("(?:人民币|CNY\\s*|RMB\\s*|¥|￥)\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?", RegexOption.IGNORE_CASE) to "CNY",
        Regex("(?:应还款额|应还金额|账单金额|应付金额|待付金额|续费金额|总计|合计|amount\\s+due|total\\s+due|total)[\\s：:为]*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元", RegexOption.IGNORE_CASE) to "CNY"
    )

    private val CN_STATEMENT_DUE_AMOUNT_PATTERNS = listOf(
        Regex("(?:本期应还款额|全部应还款额|人民币应还款额|本期账单金额|应还款额|本期应还|账单金额)[^0-9\\n。；]{0,18}?(?:人民币|RMB|CNY|¥|￥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)"),
        Regex("应还金额[\\s：:]*([0-9][0-9,]*(?:\\.\\d{1,2})?)")
    )

    private val CN_MIN_PAY_REGEX = Regex(
        "(?:最低还款额|本期最低还款额)[^0-9\\n。；]{0,16}?(?:人民币|RMB|CNY|¥|￥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)"
    )

    private val CARD_LAST4_REGEX = Regex("(?:尾号为?|卡号后四位|卡末|末四位|\\*{2,})[\\s：:]*([0-9]{4})")
    private val TX_DATE_CELL_REGEX = Regex("^(?:(\\d{4})[-/.])?(\\d{1,2})[-/.](\\d{1,2})$")
    private val TX_AMOUNT_CELL_REGEX = Regex("^(?:RMB|CNY|¥|￥|\\s)*(-?[0-9][0-9,]*\\.\\d{2})(?:\\s*元)?$", RegexOption.IGNORE_CASE)

    fun isCandidateHeader(fromAddress: String, fromName: String, subject: String): Boolean {
        val subjLower = subject.lowercase(Locale.US)
        val fromLower = fromAddress.lowercase(Locale.US)
        if (fromLower.contains("sc-noreply@") || fromLower.contains("search-console")) return false
        if (EXCLUDED_SUBJECT_KEYWORDS.any { subjLower.contains(it) }) return false

        val combined = "$subjLower ${fromName.lowercase(Locale.US)}"
        if (CANDIDATE_SUBJECT_KEYWORDS.any { combined.contains(it) }) return true

        val domain = extractRootDomain(fromLower)
        if (domain != null && (domain in KNOWN_BANK_DOMAINS || domain in KNOWN_SERVICES)) {
            return true
        }
        return false
    }

    fun extractBatch(
        emails: List<RawEmailMessage>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): EmailBatchParseResult {
        val bills = mutableListOf<ParsedFinanceBill>()
        val txs = mutableListOf<ParsedFinanceTx>()
        val repayments = mutableListOf<ParsedRepaymentEvent>()

        for (email in emails.sortedBy { it.dateMillis }) {
            parseSingle(email, zoneId, bills, txs, repayments)
        }

        return EmailBatchParseResult(
            bills = bills,
            transactions = txs,
            repayments = repayments,
            scannedCount = emails.size
        )
    }

    private fun parseSingle(
        email: RawEmailMessage,
        zoneId: ZoneId,
        outBills: MutableList<ParsedFinanceBill>,
        outTxs: MutableList<ParsedFinanceTx>,
        outRepayments: MutableList<ParsedRepaymentEvent>
    ) {
        val subjLower = email.subject.lowercase(Locale.US)
        if (EXCLUDED_SUBJECT_KEYWORDS.any { subjLower.contains(it) }) return

        val doc: Document? = email.htmlBody?.takeIf { it.isNotBlank() }?.let { Jsoup.parse(it) }
        val plainText = buildString {
            append(email.subject)
            append("\n")
            if (doc != null) {
                doc.select("script, style, noscript").remove()
                append(doc.body().text())
            } else {
                append(email.textBody.orEmpty())
            }
        }.replace(Regex("\\s+"), " ").trim()

        if (plainText.length < 15) return
        val lowerPlain = plainText.lowercase(Locale.US)
        if (EXCLUDED_SUBJECT_KEYWORDS.any { lowerPlain.contains(it) }) return
        val emailDate = Instant.ofEpochMilli(email.dateMillis).atZone(zoneId).toLocalDate()
        val fromDomain = extractRootDomain(email.fromAddress.lowercase(Locale.US))

        // 1. Check Chinese Bank Credit Card HTML Statement
        val bankName = resolveBank(fromDomain, email.fromName, email.subject, plainText)
        if (bankName != null && isChineseCreditCardStatement(email.subject, plainText)) {
            parseBankStatement(email, bankName, doc, plainText, emailDate, zoneId, outBills, outTxs, outRepayments)
            return
        }

        // 2. Check Paid Receipt / Confirmation (avoid false unpaid bills; emit paid-off signal!)
        val dueDate = extractDueDate(plainText, emailDate)
        if (isAlreadyPaidReceipt(email.subject, plainText, dueDate, emailDate)) {
            val (amtCents, currency) = extractBestAmount(plainText) ?: (0L to "CNY")
            val serviceName = resolveServiceName(fromDomain, email.fromName, email.subject, plainText).first
            outRepayments += ParsedRepaymentEvent(
                institution = serviceName,
                amountCents = amtCents,
                eventTime = email.dateMillis,
                kind = RepaymentKind.EXPLICIT_PAID_OFF,
                sourceLabel = "已付款邮件",
                currency = currency
            )
            return
        }

        // 3. Bilingual Domain / Cloud / Membership / Invoice / Utility bill extraction
        val (serviceName, defaultCategory) = resolveServiceName(fromDomain, email.fromName, email.subject, plainText)
        val domainItem = extractMentionedDomain(email.subject, plainText, fromDomain)
        val category = classifyCategory(defaultCategory, email.subject, plainText, domainItem)
        val amountPair = extractBestAmount(plainText)
        val amountCents = amountPair?.first ?: 0L
        val currency = amountPair?.second ?: "CNY"

        val score = scoreActionableEmail(
            subject = email.subject,
            text = plainText,
            dueDate = dueDate,
            amountCents = amountCents,
            domainItem = domainItem,
            isKnownService = fromDomain != null && fromDomain in KNOWN_SERVICES
        )
        if (score < 4) return

        // Require either a concrete future/recent due date with billing/renewal intent,
        // OR explicit overdue/past-due/arrears signal with an amount
        val hasBillingOrRenewalWord = listOf(
            "renew", "expir", "invoice", "payment due", "amount due", "billing", "past due", "overdue",
            "payment failed", "charged on", "subscription", "账单", "到期", "续费", "欠费", "应还", "缴费", "扣款"
        ).any { lowerPlain.contains(it) }
        if (!hasBillingOrRenewalWord) return

        val isUrgentArrears = lowerPlain.contains("past due") ||
            lowerPlain.contains("payment failed") ||
            lowerPlain.contains("overdue") ||
            lowerPlain.contains("欠费") ||
            lowerPlain.contains("停服")
        if (dueDate == null && (!isUrgentArrears || amountCents == 0L)) return

        val billMonth = YearMonth.from(dueDate ?: emailDate).toString()
        val itemTitle = domainItem ?: extractPlanTitle(email.subject)
        val keySuffix = itemTitle?.lowercase(Locale.US) ?: billMonth
        val dedupKey = "bill|${category.code}|$serviceName|$keySuffix|${dueDate ?: billMonth}"

        outBills += ParsedFinanceBill(
            dedupKey = dedupKey,
            sourceId = email.uid,
            sourceDate = email.dateMillis,
            category = category,
            institution = serviceName,
            itemTitle = itemTitle,
            amountCents = amountCents,
            dueDate = dueDate,
            billMonth = billMonth,
            currency = currency,
            source = FinanceDataSource.EMAIL,
            rawSnippet = sanitizeSnippet("${email.subject} · $plainText")
        )
    }

    private fun parseBankStatement(
        email: RawEmailMessage,
        bankName: String,
        doc: Document?,
        plainText: String,
        emailDate: LocalDate,
        zoneId: ZoneId,
        outBills: MutableList<ParsedFinanceBill>,
        outTxs: MutableList<ParsedFinanceTx>,
        outRepayments: MutableList<ParsedRepaymentEvent>
    ) {
        val cardLast4 = CARD_LAST4_REGEX.find(plainText)?.groupValues?.getOrNull(1)
        val dueDate = extractDueDate(plainText, emailDate)
            ?: SmsFinanceParser.extractDueDate(plainText, emailDate)
        val amountCents = CN_STATEMENT_DUE_AMOUNT_PATTERNS
            .firstNotNullOfOrNull { it.find(plainText)?.groupValues?.getOrNull(1)?.let(SmsFinanceParser::parseAmountCents) }
            ?: 0L
        val minPayCents = CN_MIN_PAY_REGEX.find(plainText)?.groupValues?.getOrNull(1)?.let(SmsFinanceParser::parseAmountCents)

        val billMonth = extractStatementMonth(email.subject, plainText, emailDate, dueDate)
            ?: YearMonth.from(dueDate?.minusMonths(1) ?: emailDate).toString()
        val statementDay = CreditCardCycleCalculator.extractStatementDayFromText(plainText)

        if (amountCents > 0L && dueDate != null) {
            outBills += ParsedFinanceBill(
                dedupKey = "bill|${BillCategory.CREDIT_CARD.code}|$bankName|${cardLast4.orEmpty()}|$billMonth",
                sourceId = email.uid,
                sourceDate = email.dateMillis,
                category = BillCategory.CREDIT_CARD,
                institution = bankName,
                cardLast4 = cardLast4,
                amountCents = amountCents,
                minPayCents = minPayCents,
                dueDate = dueDate,
                billMonth = billMonth,
                currency = "CNY",
                source = FinanceDataSource.EMAIL,
                rawSnippet = sanitizeSnippet("${email.subject} · 应还${String.format(Locale.US, "%.2f", amountCents / 100.0)}元"),
                statementDay = statementDay
            )
            outTxs += ParsedFinanceTx(
                dedupKey = "bill_sum|$bankName|${cardLast4.orEmpty()}|$billMonth",
                sourceId = email.uid,
                bankName = bankName,
                cardLast4 = cardLast4,
                amountCents = amountCents,
                txTime = email.dateMillis,
                txMonth = billMonth,
                txType = SmsTxType.BILL_SUMMARY,
                currency = "CNY",
                source = FinanceDataSource.EMAIL,
                summary = "${billMonth.substring(5)}月电子账单"
            )
        }

        // Parse itemized HTML transaction rows from bank e-statement tables
        if (doc != null) {
            extractStatementTableTransactions(
                doc = doc,
                emailUid = email.uid,
                bankName = bankName,
                defaultCardLast4 = cardLast4,
                statementDate = emailDate,
                zoneId = zoneId,
                outTxs = outTxs,
                outRepayments = outRepayments
            )
        }
    }

    private fun extractStatementTableTransactions(
        doc: Document,
        emailUid: Long,
        bankName: String,
        defaultCardLast4: String?,
        statementDate: LocalDate,
        zoneId: ZoneId,
        outTxs: MutableList<ParsedFinanceTx>,
        outRepayments: MutableList<ParsedRepaymentEvent>
    ) {
        val rows = doc.select("tr")
        var rowIndex = 0
        for (tr in rows) {
            // Skip outer layout wrapper rows that contain nested tables
            if (tr.select("table").isNotEmpty()) continue
            val cells = tr.select("td, th").map { it.text().trim() }.filter { it.isNotBlank() }
            if (cells.size < 3 || cells.size > 10) continue

            val joined = cells.joinToString(" ")
            if (joined.contains("交易日") || joined.contains("记账日") || joined.contains("商户名称") ||
                joined.contains("本期应还") || joined.contains("上期账单") || joined.contains("合计") ||
                joined.contains("小计") || joined.contains("最低还款")
            ) {
                continue
            }

            // Find date cell
            val dateCellIdx = cells.indexOfFirst { TX_DATE_CELL_REGEX.matches(it) }
            if (dateCellIdx < 0) continue
            val txDate = parseTxDateCell(cells[dateCellIdx], statementDate) ?: continue

            // Find last amount cell
            val amountCellIdx = cells.indexOfLast { TX_AMOUNT_CELL_REGEX.matches(it) }
            if (amountCellIdx < 0 || amountCellIdx == dateCellIdx) continue
            val rawAmt = TX_AMOUNT_CELL_REGEX.find(cells[amountCellIdx])?.groupValues?.getOrNull(1) ?: continue
            val signedCents = parseSignedCents(rawAmt) ?: continue
            if (signedCents == 0L || kotlin.math.abs(signedCents) > 50_000_000L) continue

            // Find merchant description cell (longest non-date, non-amount, non-4digit cell)
            val merchant = cells.withIndex()
                .filter { (idx, text) ->
                    idx != dateCellIdx && idx != amountCellIdx &&
                        !TX_DATE_CELL_REGEX.matches(text) &&
                        !TX_AMOUNT_CELL_REGEX.matches(text) &&
                        !text.matches(Regex("^\\d{4}$")) &&
                        text.length >= 2
                }
                .maxByOrNull { it.value.length }
                ?.value
                ?.take(48)
                ?: "信用卡消费"

            val rowCard4 = cells.firstOrNull { it.matches(Regex("^\\d{4}$")) } ?: defaultCardLast4
            val txMillis = txDate.atTime(12, 0).atZone(zoneId).toInstant().toEpochMilli()

            // Negative amount or repayment/refund keyword -> repayment signal or skip
            val isRepaymentRow = merchant.contains("还款") || merchant.contains("存入") || merchant.contains("转入")
            val isRefundRow = merchant.contains("退款") || merchant.contains("退货") || merchant.contains("冲正") || merchant.contains("返现")
            if (isRepaymentRow) {
                outRepayments += ParsedRepaymentEvent(
                    institution = bankName,
                    cardLast4 = rowCard4,
                    amountCents = kotlin.math.abs(signedCents),
                    eventTime = txMillis,
                    kind = RepaymentKind.DIRECT_REPAYMENT,
                    sourceLabel = "电子账单还款明细"
                )
                continue
            }
            if (signedCents < 0L || isRefundRow) continue

            rowIndex++
            val txMonth = YearMonth.from(txDate).toString()
            outTxs += ParsedFinanceTx(
                dedupKey = "email_spend|$bankName|${rowCard4.orEmpty()}|$txDate|$signedCents|${merchant.take(16)}|$rowIndex",
                sourceId = emailUid,
                bankName = bankName,
                cardLast4 = rowCard4,
                amountCents = signedCents,
                txTime = txMillis,
                txMonth = txMonth,
                txType = SmsTxType.SPEND,
                currency = "CNY",
                source = FinanceDataSource.EMAIL,
                summary = merchant,
                merchant = merchant
            )
        }
    }

    internal fun extractDueDate(text: String, emailDate: LocalDate): LocalDate? {
        ISO_DUE_DATE_REGEX.find(text)?.let { m ->
            safeLocalDate(
                m.groupValues[1].toIntOrNull(),
                m.groupValues[2].toIntOrNull(),
                m.groupValues[3].toIntOrNull()
            )?.let { return it }
        }
        EN_MDY_DUE_REGEX.find(text)?.let { m ->
            val month = EN_MONTHS[m.groupValues[1].lowercase(Locale.US)]
            val day = m.groupValues[2].toIntOrNull()
            val year = m.groupValues[3].toIntOrNull()
            resolveEnglishDate(year, month, day, emailDate)?.let { return it }
        }
        EN_DMY_DUE_REGEX.find(text)?.let { m ->
            val day = m.groupValues[1].toIntOrNull()
            val month = EN_MONTHS[m.groupValues[2].lowercase(Locale.US)]
            val year = m.groupValues[3].toIntOrNull()
            resolveEnglishDate(year, month, day, emailDate)?.let { return it }
        }
        US_SLASH_DUE_REGEX.find(text)?.let { m ->
            val first = m.groupValues[1].toIntOrNull()
            val second = m.groupValues[2].toIntOrNull()
            val year = m.groupValues[3].toIntOrNull()
            if (first != null && second != null && year != null) {
                val (month, day) = if (first > 12 && second <= 12) second to first else first to second
                safeLocalDate(year, month, day)?.let { return it }
            }
        }
        RELATIVE_DAYS_REGEX.find(text)?.let { m ->
            val days = (m.groupValues[1].ifBlank { m.groupValues[2] }).toLongOrNull()
            if (days != null && days in 0L..365L) {
                return emailDate.plusDays(days)
            }
        }
        return SmsFinanceParser.extractDueDate(text, emailDate)
    }

    private fun resolveEnglishDate(year: Int?, month: Int?, day: Int?, ref: LocalDate): LocalDate? {
        if (month == null || day == null || month !in 1..12 || day !in 1..31) return null
        if (year != null) return safeLocalDate(year, month, day)
        val sameYear = safeLocalDate(ref.year, month, day) ?: return null
        val diff = ChronoUnit.DAYS.between(ref, sameYear)
        return when {
            diff < -45 -> safeLocalDate(ref.year + 1, month, day) ?: sameYear
            diff > 300 -> safeLocalDate(ref.year - 1, month, day) ?: sameYear
            else -> sameYear
        }
    }

    private fun parseTxDateCell(cell: String, refDate: LocalDate): LocalDate? {
        val m = TX_DATE_CELL_REGEX.find(cell) ?: return null
        val y = m.groupValues[1].toIntOrNull()
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        val d = m.groupValues[3].toIntOrNull() ?: return null
        if (y != null) return safeLocalDate(y, mo, d)
        val year = if (mo > refDate.monthValue + 1) refDate.year - 1 else refDate.year
        return safeLocalDate(year, mo, d)
    }

    private fun extractStatementMonth(
        subject: String,
        text: String,
        emailDate: LocalDate,
        dueDate: LocalDate?
    ): String? {
        val m = Regex("(?:(\\d{4})年)?(\\d{1,2})月(?:份)?(?:信用卡)?(?:电子)?账单").find("$subject $text")
            ?: return null
        val y = m.groupValues[1].toIntOrNull()
        val mo = m.groupValues[2].toIntOrNull() ?: return null
        if (mo !in 1..12) return null
        val year = y ?: run {
            val ref = dueDate ?: emailDate
            if (mo > ref.monthValue + 1) ref.year - 1 else ref.year
        }
        return YearMonth.of(year, mo).toString()
    }

    private fun isChineseCreditCardStatement(subject: String, text: String): Boolean {
        val hasBill = subject.contains("账单") || text.contains("本期应还款额") || text.contains("到期还款日")
        val hasCard = subject.contains("信用卡") || text.contains("信用卡") || text.contains("最低还款额")
        return hasBill && hasCard
    }

    private fun isAlreadyPaidReceipt(
        subject: String,
        text: String,
        dueDate: LocalDate?,
        emailDate: LocalDate
    ): Boolean {
        val s = subject.lowercase(Locale.US)
        val t = text.lowercase(Locale.US)
        val hasFutureDue = dueDate != null && dueDate.isAfter(emailDate)
        if (hasFutureDue) return false

        val paidSignals = listOf(
            "payment received", "thank you for your payment", "your payment was successful",
            "invoice paid", "receipt from", "payment confirmation", "your receipt",
            "账单已还清", "还款成功", "续费成功", "缴费成功", "扣款成功"
        )
        val dueSignals = listOf(
            "payment due", "past due", "payment failed", "will expire", "expires on",
            "expiring", "upcoming renewal", "will renew", "即将到期", "请及时续费", "到期还款日"
        )
        return paidSignals.any { s.contains(it) || t.contains(it) } &&
            dueSignals.none { s.contains(it) || t.contains(it) }
    }

    private fun scoreActionableEmail(
        subject: String,
        text: String,
        dueDate: LocalDate?,
        amountCents: Long,
        domainItem: String?,
        isKnownService: Boolean
    ): Int {
        var score = 0
        val s = subject.lowercase(Locale.US)
        val t = text.lowercase(Locale.US)

        val strongSubject = listOf(
            "invoice", "due", "expir", "renew", "subscription", "billing", "past due", "payment failed",
            "账单", "到期", "续费", "欠费", "还款", "缴费", "会员", "域名"
        )
        if (strongSubject.any { s.contains(it) }) score += 3
        if (dueDate != null) score += 3
        if (amountCents > 0L) score += 2
        if (domainItem != null) score += 2
        if (isKnownService) score += 1

        val actionVerbs = listOf(
            "will renew", "auto-renew", "expires on", "expiring", "due on", "due date",
            "payment failed", "past due", "action required", "请及时续费", "即将到期", "自动续费", "应还"
        )
        if (actionVerbs.any { t.contains(it) }) score += 2
        return score
    }

    private fun resolveBank(
        fromDomain: String?,
        fromName: String,
        subject: String,
        text: String
    ): String? {
        if (fromDomain != null && fromDomain in KNOWN_BANK_DOMAINS) {
            return KNOWN_BANK_DOMAINS[fromDomain]
        }
        return SmsFinanceParser.normalizeInstitution("$fromName $subject")
            ?: SmsFinanceParser.normalizeInstitution(text.take(120))
    }

    private fun resolveServiceName(
        fromDomain: String?,
        fromName: String,
        subject: String,
        text: String
    ): Pair<String, BillCategory> {
        if (fromDomain != null && fromDomain in KNOWN_SERVICES) {
            return KNOWN_SERVICES.getValue(fromDomain)
        }
        val cleanName = fromName
            .replace(Regex("[\"'<>]"), "")
            .replace(Regex("(?i)\\b(no-?reply|billing|support|notifications?|team|service)\\b"), "")
            .trim()
        if (cleanName.length in 2..20) {
            return cleanName to BillCategory.MEMBERSHIP
        }
        if (fromDomain != null) {
            val brand = fromDomain.substringBefore('.').replaceFirstChar { it.uppercase(Locale.US) }
            if (brand.length >= 2) return brand to BillCategory.MEMBERSHIP
        }
        val fallback = if (subject.contains("域名") || text.contains("domain", ignoreCase = true)) {
            "域名服务" to BillCategory.DOMAIN_CLOUD
        } else {
            "订阅服务" to BillCategory.MEMBERSHIP
        }
        return fallback
    }

    private fun classifyCategory(
        defaultCategory: BillCategory,
        subject: String,
        text: String,
        domainItem: String?
    ): BillCategory {
        val combined = "$subject $text".lowercase(Locale.US)
        return when {
            domainItem != null && (combined.contains("domain") || combined.contains("域名") ||
                combined.contains("ssl") || combined.contains("renew")) -> BillCategory.DOMAIN_CLOUD
            combined.contains("云服务器") || combined.contains("ecs") || combined.contains("vps") ||
                combined.contains("server") || combined.contains("cloud") || combined.contains("域名") -> BillCategory.DOMAIN_CLOUD
            combined.contains("水费") || combined.contains("电费") || combined.contains("燃气") -> BillCategory.UTILITY
            combined.contains("话费") || combined.contains("宽带") -> BillCategory.TELECOM
            combined.contains("贷款") || combined.contains("利息") -> BillCategory.LOAN
            combined.contains("subscription") || combined.contains("membership") ||
                combined.contains("会员") || combined.contains("订阅") || combined.contains("pro") ||
                combined.contains("plus") -> BillCategory.MEMBERSHIP
            else -> defaultCategory
        }
    }

    private fun extractMentionedDomain(subject: String, text: String, fromDomain: String?): String? {
        val ignoreDomains = setOf(
            fromDomain, "qq.com", "163.com", "gmail.com", "outlook.com",
            "w3.org", "schema.org", "apple.com", "google.com", "stripe.com"
        )
        for (source in listOf(subject, text.take(400))) {
            for (match in DOMAIN_NAME_REGEX.findAll(source)) {
                val candidate = match.groupValues[1].lowercase(Locale.US)
                if (candidate !in ignoreDomains &&
                    (fromDomain == null || !candidate.endsWith(".$fromDomain")) &&
                    !candidate.startsWith("www.")
                ) {
                    return candidate
                }
            }
        }
        return null
    }

    private fun extractPlanTitle(subject: String): String? {
        val knownPlans = listOf(
            "ChatGPT Plus", "ChatGPT Pro", "Claude Pro", "GitHub Copilot", "GitHub Pro",
            "iCloud+", "Apple One", "Google One", "Microsoft 365", "Cursor Pro", "Windsurf Pro",
            "超级会员", "大会员", "黑胶VIP", "百度网盘", "WPS会员", "88VIP", "京东PLUS"
        )
        knownPlans.firstOrNull { subject.contains(it, ignoreCase = true) }?.let { return it }
        return null
    }

    internal fun extractBestAmount(text: String): Pair<Long, String>? {
        for ((regex, currency) in CURRENCY_AMOUNT_PATTERNS) {
            val match = regex.find(text) ?: continue
            val cents = SmsFinanceParser.parseAmountCents(match.groupValues[1]) ?: continue
            if (cents > 0L) return cents to currency
        }
        return null
    }

    private fun extractRootDomain(email: String): String? {
        val domain = email.substringAfter('@', "").trim().lowercase(Locale.US)
        if (domain.isBlank() || !domain.contains('.')) return null
        val parts = domain.split('.')
        if (parts.size <= 2) return domain
        val lastTwo = "${parts[parts.size - 2]}.${parts.last()}"
        return if (lastTwo in setOf("com.cn", "net.cn", "org.cn", "co.uk")) {
            parts.takeLast(3).joinToString(".")
        } else {
            lastTwo
        }
    }

    private fun safeLocalDate(year: Int?, month: Int?, day: Int?): LocalDate? {
        if (year == null || month == null || day == null) return null
        if (year !in 2015..2040 || month !in 1..12 || day !in 1..31) return null
        val maxDay = YearMonth.of(year, month).lengthOfMonth()
        return LocalDate.of(year, month, day.coerceAtMost(maxDay))
    }

    private fun parseSignedCents(raw: String): Long? {
        val cleaned = raw.replace(",", "").trim()
        val value = cleaned.toDoubleOrNull() ?: return null
        return (value * 100.0).roundToLong()
    }

    private fun sanitizeSnippet(body: String): String {
        val compact = body.replace(Regex("\\s+"), " ").trim()
        return if (compact.length > 140) compact.take(137) + "..." else compact
    }
}
