package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.SmsTxType
import com.smartclock.domain.model.formatYuanPlain
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToLong

data class RawSmsMessage(
    val id: Long,
    val address: String,
    val body: String,
    val dateMillis: Long
)

data class ParsedSmsBill(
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
    val isPaid: Boolean = false,
    val rawSnippet: String
)

data class ParsedSmsTransaction(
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

data class SmsPaidOffSignal(
    val institution: String,
    val cardLast4: String?,
    val smsDate: Long,
    val billMonthHint: String?
)

data class SmsParseOutcome(
    val bill: ParsedSmsBill? = null,
    val billSummaryTx: ParsedSmsTransaction? = null,
    val spendTx: ParsedSmsTransaction? = null,
    val paidOff: SmsPaidOffSignal? = null
)

data class SmsBatchParseResult(
    val bills: List<ParsedSmsBill>,
    val transactions: List<ParsedSmsTransaction>,
    val scannedCount: Int
)

object SmsFinanceParser {

    private val GENERIC_TAGS = setOf(
        "账单提醒", "电子账单", "智能交费提醒", "还款提醒", "温馨提示",
        "消费提醒", "交易提醒", "欠费提醒", "缴费提醒", "续费提醒",
        "服务提醒", "账单通知", "到期提醒", "扣款提醒"
    )

    private val NOISE_KEYWORDS = listOf(
        "验证码", "动态码", "校验码", "动态密码", "切勿泄露",
        "退订", "回T", "回TD", "回N", "拒收请回复", "拒收回复",
        "乐刷", "合利宝", "盛付通", "招财进宝", "支付通", "联动优势", "金大宝", "拉卡拉",
        "刷卡机", "POS", "费率低至", "办理信用卡", "预审批",
        "授信额度", "可借额度", "最高可借", "最高可享", "消费分期额度",
        "单笔消费满", "消费满", "满减", "立减", "抽红包", "赢好礼", "领券",
        "限时优惠", "临时额度", "固定额度", "可调至", "调额", "提额",
        "积分即将", "积分兑换", "特邀您", "诚邀您",
        "系统升级", "停水通知", "计划停电", "停气通知", "温馨提示：我行将于",
        "交易失败", "未成功", "扣款失败", "支付失败", "消费失败",
        "已撤销", "撤消", "退货", "退款", "冲正", "入账退回"
    )

    private val DEBIT_ONLY_KEYWORDS = listOf(
        "储蓄卡", "借记卡", "一卡通", "活期账户", "活期储蓄", "工资卡",
        "跨行转账", "行内转账", "转账收入", "转账支出", "代发工资", "收款人", "提现"
    )

    private val CREDIT_CARD_BANKS = setOf(
        "农业银行", "宁波银行", "浙商银行", "光大银行", "华夏银行", "中国银行",
        "中信银行", "平安银行", "民生银行", "广发银行", "招商银行", "工商银行",
        "建设银行", "交通银行", "浦发银行", "兴业银行", "邮储银行", "杭州银行",
        "上海银行", "北京银行", "南京银行", "江苏银行"
    )

    private val SIGNATURE_REGEX = Regex("[【\\[]([^】\\]]{2,20})[】\\]]")
    private val LAST4_REGEX = Regex("(?:尾号为?|卡号后四位|后四位|末四位|\\*{2,})[\\s：:为]*([0-9]{4})")
    private val BILL_MONTH_REGEX = Regex("(?:(\\d{4})年)?(\\d{1,2})月(?:份)?(?:的)?(?:信用卡|人民币|本期|电子)?账单")

    private val FULL_DUE_DATE_REGEX = Regex(
        "(?:到期还款日|最后还款日|还款日|请于|请在|请务必于|将于|截至)[^。；\\n]{0,18}?(\\d{4})[年\\-/.](\\d{1,2})[月\\-/.](\\d{1,2})[日号]?"
    )
    private val MD_DUE_AFTER_REGEX = Regex(
        "(?:到期还款日|最后还款日|还款日期|还款日|到期日)[\\s：:为是]*(\\d{1,2})月(\\d{1,2})[日号]?"
    )
    private val MD_DUE_PLEASE_REGEX = Regex(
        "(?:请于|请在|请务必于|最迟于|于)[\\s]*(\\d{1,2})月(\\d{1,2})[日号]?(?:当天|之前|前)?(?:\\d{1,2}:\\d{2}前)?[^。；\\n]{0,18}?(?:还款|还清|交清|结清|缴清|存入|缴费|交费|续费)"
    )
    private val MD_DUE_BEFORE_REGEX = Regex(
        "(\\d{1,2})月(\\d{1,2})[日号]?[\\s]*(?:是您|为您的|之前|前)(?:[^。；\\n]{0,14}?(?:到期还款日|还款|还清|交清|结清|缴清|缴费|交费))"
    )
    private val THIS_MONTH_DUE_REGEX = Regex(
        "(?:请于|请在|截至)?本月(\\d{1,2})[日号]?(?:前|之前|当天)?"
    )

    private val CC_BILL_AMOUNT_PATTERNS = listOf(
        Regex("(?:还需还款|剩余未还|未还金额|待还金额|全部应还款额|本期应还款额|人民币应还款额|应还款额|应还金额|账单金额|本期账单)[^0-9\\n。；]{0,16}?(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"),
        Regex("账单[：:]\\s*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元"),
        Regex("应还(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元")
    )

    private val MIN_PAY_REGEX = Regex(
        "最低还款额[^0-9\\n。；]{0,12}?(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)"
    )

    private val LOAN_AMOUNT_REGEX = Regex(
        "(?:应付利息预计为?|应还本息|本期应还|待还金额|待还|账单金额|账单|应还)[^0-9\\n。；]{0,12}?(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val UTILITY_AMOUNT_PATTERNS = listOf(
        Regex("(?:共欠费|已欠费|欠费金额为?|欠费|应缴金额|应付金额)[\\s：:为]*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"),
        Regex("(?:水费|电费|燃气费|气费|消费金额)[\\s：:为]*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?")
    )

    private val LOW_BALANCE_REGEX = Regex(
        "(?:可用余额为?|当前余额为?|账户余额为?)[\\s：:为]*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val TELECOM_AMOUNT_REGEX = Regex(
        "(?:已欠费|欠费|本期应付金额为?|应缴话费|应付金额为?|账单金额为?)[\\s：:为]*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val SPEND_PATTERNS = listOf(
        Regex("(?:消费|刷卡消费|网上消费|快捷支付|网上支付|扣收ETC费用|消费支出)\\s*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*(?:元|RMB)?"),
        Regex("支出\\s*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元")
    )

    private val PAID_OFF_PATTERNS = listOf(
        "本期账单已还清",
        "本期人民币账单已还清",
        "人民币账单已还清",
        "账单已还清",
        "已全额还清",
        "本期账单无需还款",
        "无需还款",
        "应还0.00元",
        "应还款额0.00元",
        "应还款额为0.00元"
    )

    fun parseBatch(
        messages: List<RawSmsMessage>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SmsBatchParseResult {
        val sorted = messages.sortedBy { it.dateMillis }
        val billsByKey = linkedMapOf<String, ParsedSmsBill>()
        val txByKey = linkedMapOf<String, ParsedSmsTransaction>()

        for (sms in sorted) {
            val outcome = parseSingle(sms, zoneId)

            outcome.paidOff?.let { signal ->
                markMatchingBillsPaid(billsByKey, signal)
            }

            outcome.bill?.let { newBill ->
                val existing = billsByKey[newBill.dedupKey]
                if (existing == null) {
                    billsByKey[newBill.dedupKey] = newBill
                } else {
                    billsByKey[newBill.dedupKey] = existing.copy(
                        smsId = newBill.smsId,
                        smsDate = maxOf(existing.smsDate, newBill.smsDate),
                        amountCents = if (newBill.amountCents > 0L) newBill.amountCents else existing.amountCents,
                        minPayCents = newBill.minPayCents ?: existing.minPayCents,
                        dueDate = newBill.dueDate ?: existing.dueDate,
                        rawSnippet = newBill.rawSnippet
                    )
                }
            }

            outcome.billSummaryTx?.let { summaryTx ->
                val existing = txByKey[summaryTx.dedupKey]
                if (existing == null || summaryTx.amountCents > existing.amountCents) {
                    txByKey[summaryTx.dedupKey] = summaryTx
                }
            }

            outcome.spendTx?.let { spendTx ->
                txByKey.putIfAbsent(spendTx.dedupKey, spendTx)
            }
        }

        return SmsBatchParseResult(
            bills = billsByKey.values.toList(),
            transactions = txByKey.values.toList(),
            scannedCount = messages.size
        )
    }

    fun parseSingle(
        sms: RawSmsMessage,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SmsParseOutcome {
        val body = sms.body.trim()
        if (body.length < 10) return SmsParseOutcome()
        if (isNoise(body)) return SmsParseOutcome()

        val institution = resolveInstitution(sms.address, body) ?: return SmsParseOutcome()
        val cardLast4 = extractCardLast4(body)
        val smsDate = Instant.ofEpochMilli(sms.dateMillis).atZone(zoneId).toLocalDate()
        val snippet = sanitizeSnippet(body)

        // 1. Check paid-off signal first (must not be a "请于X日前还清" due reminder)
        if (isPaidOffMessage(body)) {
            val monthHint = extractBillMonth(body, smsDate, null)
            return SmsParseOutcome(
                paidOff = SmsPaidOffSignal(
                    institution = institution,
                    cardLast4 = cardLast4,
                    smsDate = sms.dateMillis,
                    billMonthHint = monthHint
                )
            )
        }

        // 2. Credit card bill
        if (isCreditCardBank(institution) && isCreditCardBillMessage(body)) {
            val amountCents = extractFirstAmount(body, CC_BILL_AMOUNT_PATTERNS)
            val dueDate = extractDueDate(body, smsDate)
            if (amountCents != null && amountCents > 0L && (dueDate != null || body.contains("到期还款日"))) {
                val billMonth = extractBillMonth(body, smsDate, dueDate)
                    ?: YearMonth.from(dueDate?.minusMonths(1) ?: smsDate).toString()
                val minPayCents = MIN_PAY_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
                val dedupKey = "bill|${BillCategory.CREDIT_CARD.code}|$institution|${cardLast4.orEmpty()}|$billMonth"
                val bill = ParsedSmsBill(
                    dedupKey = dedupKey,
                    smsId = sms.id,
                    smsDate = sms.dateMillis,
                    category = BillCategory.CREDIT_CARD,
                    institution = institution,
                    cardLast4 = cardLast4,
                    amountCents = amountCents,
                    minPayCents = minPayCents,
                    dueDate = dueDate,
                    billMonth = billMonth,
                    isPaid = false,
                    rawSnippet = snippet
                )
                val isRemainingOnly = body.contains("还需还款") || body.contains("剩余未还") || body.contains("未还金额")
                val summaryTx = if (!isRemainingOnly || body.contains("本期账单")) {
                    ParsedSmsTransaction(
                        dedupKey = "bill_sum|$institution|${cardLast4.orEmpty()}|$billMonth",
                        smsId = sms.id,
                        bankName = institution,
                        cardLast4 = cardLast4,
                        amountCents = amountCents,
                        txTime = sms.dateMillis,
                        txMonth = billMonth,
                        txType = SmsTxType.BILL_SUMMARY,
                        summary = "${billMonth.substring(5)}月信用卡账单"
                    )
                } else {
                    null
                }
                return SmsParseOutcome(bill = bill, billSummaryTx = summaryTx)
            }
        }

        // 3. Loan / consumer credit (rural bank interest, Huabei, Baitiao, Douyin Yuefu, 1688 ChengEShe)
        if (isLoanOrCreditLineBill(institution, body)) {
            val amountCents = LOAN_AMOUNT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
            val dueDate = extractDueDate(body, smsDate)
            if (amountCents != null && amountCents > 0L && dueDate != null) {
                val billMonth = extractBillMonth(body, smsDate, dueDate)
                    ?: YearMonth.from(dueDate).toString()
                val dedupKey = "bill|${BillCategory.LOAN.code}|$institution|${cardLast4.orEmpty()}|$billMonth"
                return SmsParseOutcome(
                    bill = ParsedSmsBill(
                        dedupKey = dedupKey,
                        smsId = sms.id,
                        smsDate = sms.dateMillis,
                        category = BillCategory.LOAN,
                        institution = institution,
                        cardLast4 = cardLast4,
                        amountCents = amountCents,
                        minPayCents = null,
                        dueDate = dueDate,
                        billMonth = billMonth,
                        isPaid = false,
                        rawSnippet = snippet
                    )
                )
            }
        }

        // 4. Utilities (water, gas, electricity)
        if (isUtilityBill(institution, body)) {
            val dueDate = extractDueDate(body, smsDate)
            val arrears = extractFirstAmount(body, UTILITY_AMOUNT_PATTERNS)
            val lowBalance = if (body.contains("低于") || body.contains("余额不足") || body.contains("及时充值")) {
                LOW_BALANCE_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
            } else {
                null
            }
            val amountCents = arrears ?: lowBalance ?: 0L
            val isUrgentLowBalance = lowBalance != null && arrears == null
            if (dueDate != null || (amountCents > 0L && (body.contains("欠费") || isUrgentLowBalance || body.contains("交清")))) {
                val billMonth = YearMonth.from(dueDate ?: smsDate).toString()
                val dedupKey = "bill|${BillCategory.UTILITY.code}|$institution|${billMonth}"
                return SmsParseOutcome(
                    bill = ParsedSmsBill(
                        dedupKey = dedupKey,
                        smsId = sms.id,
                        smsDate = sms.dateMillis,
                        category = BillCategory.UTILITY,
                        institution = institution,
                        cardLast4 = null,
                        amountCents = amountCents,
                        minPayCents = null,
                        dueDate = dueDate,
                        billMonth = billMonth,
                        isPaid = false,
                        rawSnippet = snippet
                    )
                )
            }
        }

        // 5. Telecom arrears / bills
        if (isTelecomBill(institution, body)) {
            val amountCents = TELECOM_AMOUNT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
            val dueDate = extractDueDate(body, smsDate)
            if (amountCents != null && amountCents > 0L) {
                val billMonth = YearMonth.from(dueDate ?: smsDate).toString()
                val dedupKey = "bill|${BillCategory.TELECOM.code}|$institution|$billMonth"
                return SmsParseOutcome(
                    bill = ParsedSmsBill(
                        dedupKey = dedupKey,
                        smsId = sms.id,
                        smsDate = sms.dateMillis,
                        category = BillCategory.TELECOM,
                        institution = institution,
                        cardLast4 = null,
                        amountCents = amountCents,
                        minPayCents = null,
                        dueDate = dueDate,
                        billMonth = billMonth,
                        isPaid = false,
                        rawSnippet = snippet
                    )
                )
            }
        }

        // 6. Cloud / subscription expiry renewal
        if (isSubscriptionRenewal(institution, body)) {
            val dueDate = extractDueDate(body, smsDate)
            if (dueDate != null) {
                val amountCents = LOAN_AMOUNT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents) ?: 0L
                val billMonth = YearMonth.from(dueDate).toString()
                val dedupKey = "bill|${BillCategory.SUBSCRIPTION.code}|$institution|$dueDate"
                return SmsParseOutcome(
                    bill = ParsedSmsBill(
                        dedupKey = dedupKey,
                        smsId = sms.id,
                        smsDate = sms.dateMillis,
                        category = BillCategory.SUBSCRIPTION,
                        institution = institution,
                        cardLast4 = null,
                        amountCents = amountCents,
                        minPayCents = null,
                        dueDate = dueDate,
                        billMonth = billMonth,
                        isPaid = false,
                        rawSnippet = snippet
                    )
                )
            }
        }

        // 7. Credit card individual spend transaction
        if (isCreditCardBank(institution) && isCreditCardSpendMessage(body)) {
            val amountCents = extractFirstAmount(body, SPEND_PATTERNS)
            if (amountCents != null && amountCents > 0L) {
                val txMonth = YearMonth.from(smsDate).toString()
                val fiveMinBucket = sms.dateMillis / 300_000L
                val dedupKey = "spend|$institution|${cardLast4.orEmpty()}|$amountCents|$fiveMinBucket"
                val label = if (body.contains("ETC", ignoreCase = true)) {
                    "ETC扣费 ${formatYuanPlain(amountCents)}元"
                } else {
                    "刷卡消费 ${formatYuanPlain(amountCents)}元"
                }
                return SmsParseOutcome(
                    spendTx = ParsedSmsTransaction(
                        dedupKey = dedupKey,
                        smsId = sms.id,
                        bankName = institution,
                        cardLast4 = cardLast4,
                        amountCents = amountCents,
                        txTime = sms.dateMillis,
                        txMonth = txMonth,
                        txType = SmsTxType.SPEND,
                        summary = label
                    )
                )
            }
        }

        return SmsParseOutcome()
    }

    private fun markMatchingBillsPaid(
        billsByKey: MutableMap<String, ParsedSmsBill>,
        signal: SmsPaidOffSignal
    ) {
        val maxWindowMs = 45L * 86_400_000L
        billsByKey.entries.forEach { entry ->
            val bill = entry.value
            if (bill.isPaid) return@forEach
            if (bill.institution != signal.institution) return@forEach
            val cardMatches = signal.cardLast4 == null || bill.cardLast4 == null || signal.cardLast4 == bill.cardLast4
            if (!cardMatches) return@forEach
            val monthMatches = signal.billMonthHint != null && signal.billMonthHint == bill.billMonth
            val timeMatches = signal.smsDate >= bill.smsDate && (signal.smsDate - bill.smsDate) <= maxWindowMs
            if (monthMatches || timeMatches) {
                entry.setValue(bill.copy(isPaid = true))
            }
        }
    }

    private fun isNoise(body: String): Boolean {
        if (NOISE_KEYWORDS.any { body.contains(it, ignoreCase = true) }) {
            return true
        }
        // Promotional installment offers without an actual statement due date
        if ((body.contains("办理分期") || body.contains("账单分期") || body.contains("专享分期")) &&
            !body.contains("到期还款日") && !body.contains("应还款额") && !body.contains("本期账单")
        ) {
            return true
        }
        return false
    }

    private fun isPaidOffMessage(body: String): Boolean {
        if (body.contains("前还清") || body.contains("前请还清") || body.contains("尽快还清") || body.contains("及时还清")) {
            return false
        }
        return PAID_OFF_PATTERNS.any { body.contains(it) }
    }

    private fun isCreditCardBank(institution: String): Boolean = institution in CREDIT_CARD_BANKS

    private fun isCreditCardBillMessage(body: String): Boolean {
        if (DEBIT_ONLY_KEYWORDS.any { body.contains(it) }) return false
        val hasCardOrStatement = body.contains("信用卡") || body.contains("账单")
        val hasBillSignal = body.contains("到期还款日") ||
            body.contains("最后还款日") ||
            body.contains("应还款额") ||
            body.contains("应还金额") ||
            body.contains("未还金额") ||
            body.contains("还需还款") ||
            body.contains("最低还款额") ||
            body.contains("账单金额") ||
            (body.contains("本期账单") && (body.contains("还款") || body.contains("元"))) ||
            (body.contains("月账单") && body.contains("还款日"))
        return hasCardOrStatement && hasBillSignal
    }

    private fun isLoanOrCreditLineBill(institution: String, body: String): Boolean {
        if (institution in setOf("花呗", "京东白条", "抖音月付", "1688诚e赊")) {
            return (body.contains("账单") || body.contains("待还") || body.contains("应还")) &&
                (body.contains("还款日") || body.contains("前还清") || body.contains("前还款"))
        }
        val isLoan = body.contains("借款合同") || body.contains("应付利息") ||
            body.contains("房贷") || body.contains("车贷") || body.contains("贷款")
        val hasDue = body.contains("存入足额") || body.contains("应还") || body.contains("应付利息")
        return isLoan && hasDue
    }

    private fun isUtilityBill(institution: String, body: String): Boolean {
        val isUtilEntity = institution.contains("水务") || institution.contains("自来水") ||
            institution.contains("燃气") || institution.contains("电力") || institution == "国家电网"
        if (!isUtilEntity) return false
        return body.contains("水费") || body.contains("电费") || body.contains("天然气") ||
            body.contains("燃气") || body.contains("欠费") || body.contains("可用余额") ||
            body.contains("智能交费")
    }

    private fun isTelecomBill(institution: String, body: String): Boolean {
        if (institution !in setOf("中国电信", "中国移动", "中国联通")) return false
        return body.contains("已欠费") || body.contains("欠费停机") ||
            body.contains("本期应付金额") || body.contains("应缴话费")
    }

    private fun isSubscriptionRenewal(institution: String, body: String): Boolean {
        if (institution !in setOf("腾讯云", "阿里云")) return false
        return body.contains("到期") && body.contains("续费")
    }

    private fun isCreditCardSpendMessage(body: String): Boolean {
        if (DEBIT_ONLY_KEYWORDS.any { body.contains(it) }) return false
        if (body.contains("账单") || body.contains("到期还款日") || body.contains("还款") || body.contains("入账")) {
            return false
        }
        val mentionsCreditCard = body.contains("信用卡")
        val hasSpendVerb = body.contains("消费") || body.contains("刷卡") ||
            body.contains("扣收ETC费用") || body.contains("快捷支付") || body.contains("网上支付")
        return mentionsCreditCard && hasSpendVerb
    }

    internal fun resolveInstitution(address: String, body: String): String? {
        val signatures = SIGNATURE_REGEX.findAll(body)
            .map { it.groupValues[1].trim() }
            .filter { it.isNotBlank() && it !in GENERIC_TAGS }
            .toList()

        for (sig in signatures) {
            normalizeInstitution(sig)?.let { return it }
        }

        val cleanAddress = address.filter { it.isDigit() }
        val byAddress = when {
            cleanAddress.endsWith("95599") || cleanAddress.startsWith("95599") -> "农业银行"
            cleanAddress.endsWith("95574") || cleanAddress.startsWith("95574") -> "宁波银行"
            cleanAddress.endsWith("95527") || cleanAddress.startsWith("95527") -> "浙商银行"
            cleanAddress.endsWith("95595") || cleanAddress.startsWith("95595") -> "光大银行"
            cleanAddress.endsWith("95577") || cleanAddress.startsWith("95577") -> "华夏银行"
            cleanAddress.endsWith("95566") || cleanAddress.startsWith("95566") -> "中国银行"
            cleanAddress.endsWith("95558") || cleanAddress.startsWith("95558") -> "中信银行"
            cleanAddress.endsWith("95511") || cleanAddress.startsWith("95511") -> "平安银行"
            cleanAddress.endsWith("95568") || cleanAddress.startsWith("95568") -> "民生银行"
            cleanAddress.endsWith("95508") || cleanAddress.startsWith("95508") -> "广发银行"
            cleanAddress.endsWith("95555") || cleanAddress.startsWith("95555") -> "招商银行"
            cleanAddress.endsWith("95588") || cleanAddress.startsWith("95588") -> "工商银行"
            cleanAddress.endsWith("95533") || cleanAddress.startsWith("95533") -> "建设银行"
            cleanAddress.endsWith("95559") || cleanAddress.startsWith("95559") -> "交通银行"
            cleanAddress.endsWith("95528") || cleanAddress.startsWith("95528") -> "浦发银行"
            cleanAddress.endsWith("95561") || cleanAddress.startsWith("95561") -> "兴业银行"
            cleanAddress.endsWith("95580") || cleanAddress.startsWith("95580") -> "邮储银行"
            cleanAddress.endsWith("95598") || cleanAddress.startsWith("95598") -> "国家电网"
            cleanAddress.endsWith("10000") || cleanAddress.endsWith("10001") -> "中国电信"
            cleanAddress.endsWith("10086") -> "中国移动"
            cleanAddress.endsWith("10010") -> "中国联通"
            cleanAddress.endsWith("96596") -> "浙江农信"
            else -> null
        }
        if (byAddress != null) return byAddress

        // Fallback to raw signature if utility/bank-like
        val fallbackSig = signatures.firstOrNull { sig ->
            sig.contains("银行") || sig.contains("水务") || sig.contains("燃气") ||
                sig.contains("电力") || sig.contains("农信") || sig.contains("农商")
        }
        if (fallbackSig != null) return fallbackSig

        // Fallback keyword in body
        return when {
            body.contains("花呗") -> "花呗"
            body.contains("白条") -> "京东白条"
            body.contains("抖音月付") -> "抖音月付"
            body.contains("诚e赊") -> "1688诚e赊"
            body.contains("永安水务") -> "永安水务"
            body.contains("华润燃气") -> "华润燃气"
            body.contains("腾讯云") -> "腾讯云"
            body.contains("阿里云") -> "阿里云"
            else -> null
        }
    }

    private fun normalizeInstitution(raw: String): String? = when {
        raw.contains("农业银行") || raw.contains("农行") -> "农业银行"
        raw.contains("宁波银行") -> "宁波银行"
        raw.contains("浙商银行") -> "浙商银行"
        raw.contains("光大银行") || raw.contains("光大信用卡") -> "光大银行"
        raw.contains("华夏") -> "华夏银行"
        raw.contains("中国银行") || raw.contains("中行") -> "中国银行"
        raw.contains("中信") -> "中信银行"
        raw.contains("平安") -> "平安银行"
        raw.contains("民生") -> "民生银行"
        raw.contains("广发") -> "广发银行"
        raw.contains("招商") || raw.contains("招行") -> "招商银行"
        raw.contains("工商银行") || raw.contains("工行") -> "工商银行"
        raw.contains("建设银行") || raw.contains("建行") -> "建设银行"
        raw.contains("交通银行") || raw.contains("交行") -> "交通银行"
        raw.contains("浦发") -> "浦发银行"
        raw.contains("兴业") -> "兴业银行"
        raw.contains("邮储") || raw.contains("邮政储蓄") -> "邮储银行"
        raw.contains("杭州银行") -> "杭州银行"
        raw.contains("上海银行") -> "上海银行"
        raw.contains("北京银行") -> "北京银行"
        raw.contains("南京银行") -> "南京银行"
        raw.contains("江苏银行") -> "江苏银行"
        raw.contains("农商") -> raw
        raw.contains("浙江农信") -> "浙江农信"
        raw.contains("花呗") -> "花呗"
        raw.contains("京东金融") || raw.contains("白条") -> "京东白条"
        raw.contains("抖音月付") -> "抖音月付"
        raw.contains("诚e赊") || raw.contains("1688") -> "1688诚e赊"
        raw.contains("永安水务") -> "永安水务"
        raw.contains("华润燃气") -> "华润燃气"
        raw.contains("电力") || raw.contains("国家电网") || raw.contains("国网") -> "国家电网"
        raw.contains("电信") -> "中国电信"
        raw.contains("移动") -> "中国移动"
        raw.contains("联通") -> "中国联通"
        raw.contains("腾讯云") -> "腾讯云"
        raw.contains("阿里云") -> "阿里云"
        else -> null
    }

    private fun extractCardLast4(body: String): String? =
        LAST4_REGEX.find(body)?.groupValues?.getOrNull(1)

    internal fun extractDueDate(body: String, smsDate: LocalDate): LocalDate? {
        FULL_DUE_DATE_REGEX.find(body)?.let { match ->
            val y = match.groupValues[1].toIntOrNull()
            val m = match.groupValues[2].toIntOrNull()
            val d = match.groupValues[3].toIntOrNull()
            safeLocalDate(y, m, d)?.let { return it }
        }

        val mdMatch = MD_DUE_AFTER_REGEX.find(body)
            ?: MD_DUE_PLEASE_REGEX.find(body)
            ?: MD_DUE_BEFORE_REGEX.find(body)
        if (mdMatch != null) {
            val m = mdMatch.groupValues[1].toIntOrNull()
            val d = mdMatch.groupValues[2].toIntOrNull()
            resolveMonthDay(m, d, smsDate)?.let { return it }
        }

        THIS_MONTH_DUE_REGEX.find(body)?.let { match ->
            val d = match.groupValues[1].toIntOrNull()
            if (d != null && d in 1..31) {
                val clamped = d.coerceAtMost(smsDate.lengthOfMonth())
                return smsDate.withDayOfMonth(clamped)
            }
        }

        return null
    }

    private fun resolveMonthDay(month: Int?, day: Int?, smsDate: LocalDate): LocalDate? {
        if (month == null || day == null || month !in 1..12 || day !in 1..31) return null
        val sameYear = safeLocalDate(smsDate.year, month, day) ?: return null
        val diffDays = ChronoUnit.DAYS.between(smsDate, sameYear)
        return when {
            diffDays < -45 -> safeLocalDate(smsDate.year + 1, month, day) ?: sameYear
            diffDays > 300 -> safeLocalDate(smsDate.year - 1, month, day) ?: sameYear
            else -> sameYear
        }
    }

    private fun safeLocalDate(year: Int?, month: Int?, day: Int?): LocalDate? {
        if (year == null || month == null || day == null) return null
        if (year !in 2015..2040 || month !in 1..12 || day !in 1..31) return null
        val maxDay = YearMonth.of(year, month).lengthOfMonth()
        return LocalDate.of(year, month, day.coerceAtMost(maxDay))
    }

    private fun extractBillMonth(body: String, smsDate: LocalDate, dueDate: LocalDate?): String? {
        val match = BILL_MONTH_REGEX.find(body) ?: return null
        val explicitYear = match.groupValues[1].toIntOrNull()
        val month = match.groupValues[2].toIntOrNull() ?: return null
        if (month !in 1..12) return null
        val year = explicitYear ?: run {
            val ref = dueDate ?: smsDate
            if (month > ref.monthValue + 1) ref.year - 1 else ref.year
        }
        return YearMonth.of(year, month).toString()
    }

    private fun extractFirstAmount(body: String, patterns: List<Regex>): Long? {
        for (pattern in patterns) {
            val match = pattern.find(body) ?: continue
            val cents = parseAmountCents(match.groupValues[1])
            if (cents != null && cents > 0L) return cents
        }
        return null
    }

    internal fun parseAmountCents(raw: String): Long? {
        val cleaned = raw.replace(",", "").trim()
        val value = cleaned.toDoubleOrNull() ?: return null
        if (value <= 0.0 || value > 1_000_000.0) return null
        return (value * 100.0).roundToLong()
    }

    private fun sanitizeSnippet(body: String): String {
        val compact = body.replace(Regex("\\s+"), " ").trim()
        return if (compact.length > 140) compact.take(137) + "..." else compact
    }
}
