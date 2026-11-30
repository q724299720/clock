package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.FinanceDataSource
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

data class SmsParseOutcome(
    val bill: ParsedFinanceBill? = null,
    val billSummaryTx: ParsedFinanceTx? = null,
    val spendTx: ParsedFinanceTx? = null,
    val repayment: ParsedRepaymentEvent? = null,
    val incomingCredit: ParsedIncomingCredit? = null
)

data class SmsBatchParseResult(
    val bills: List<ParsedFinanceBill>,
    val transactions: List<ParsedFinanceTx>,
    val repayments: List<ParsedRepaymentEvent>,
    val scannedCount: Int,
    val incomingCredits: List<ParsedIncomingCredit> = emptyList()
)

object SmsFinanceParser {

    private val GENERIC_TAGS = setOf(
        "账单提醒", "电子账单", "智能交费提醒", "智能交费账单", "还款提醒", "温馨提示",
        "消费提醒", "交易提醒", "欠费提醒", "缴费提醒", "续费提醒",
        "服务提醒", "账单通知", "到期提醒", "扣款提醒", "话费提醒", "余额不足提醒"
    )

    private val ABSOLUTE_NOISE_KEYWORDS = listOf(
        "验证码", "动态码", "校验码", "动态密码", "切勿泄露",
        "交易失败", "未成功", "扣款失败", "支付失败", "消费失败",
        "已撤销", "撤消", "退货", "退款", "冲正", "入账退回"
    )

    private val PROMO_NOISE_KEYWORDS = listOf(
        "退订", "回T", "回TD", "回N", "拒收请回复", "拒收回复",
        "乐刷", "合利宝", "盛付通", "招财进宝", "支付通", "联动优势", "金大宝", "拉卡拉", "瑞银信",
        "刷卡机", "POS", "费率低至", "办理信用卡", "预审批",
        "授信额度", "可借额度", "最高可借", "最高可享", "消费分期额度",
        "单笔消费满", "消费满", "满减", "立减", "抽红包", "赢好礼", "领券",
        "临时额度", "固定额度", "可调至", "调额", "提额",
        "积分即将", "积分兑换", "积分过期", "特邀您", "诚邀您",
        "系统升级", "停水通知", "计划停电", "停气通知", "温馨提示：我行将于"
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
    private val LAST4_REGEX = Regex("(?:尾号为?|卡号后四位|后四位|末四位|卡末|您(?=\\d{4}账户)|账户|扣款账号|\\*{2,})[\\s：:为]*([0-9]{4})")
    private val BILL_MONTH_REGEX = Regex("(?:(\\d{4})年)?(\\d{1,2})月(?:份)?(?:的)?(?:信用卡|人民币|本期|电子)?账单")

    private val FULL_DUE_DATE_REGEX = Regex(
        "(?:到期还款日|最后还款日|还款日|请于|请在|请务必于|将于|截至|首次扣款日)[^。；\\n]{0,18}?(\\d{4})[年\\-/.](\\d{1,2})[月\\-/.](\\d{1,2})[日号]?"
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
        Regex("(?:还需还款|剩余应还|剩余未还|未还金额|待还金额|全部应还款额|本期应还款额|人民币应还款额|应还款额|应还金额|账单金额|本期账单)[^0-9\\n。；]{0,16}?(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"),
        Regex("账单[：:]\\s*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元"),
        Regex("应还(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元")
    )

    private val MIN_PAY_REGEX = Regex(
        "最低还款额[^0-9\\n。；]{0,12}?(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)"
    )

    private val LOAN_AMOUNT_REGEX = Regex(
        "(?:应付利息预计为?|应还本息|扣款人民币|扣款金额为?|本期应还|待还金额|待还|账单金额|账单|应还)[^0-9\\n。；]{0,12}?(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val UTILITY_AMOUNT_PATTERNS = listOf(
        Regex("(?:共欠费|已欠费|欠费金额为?|欠费|应缴金额|应付金额)[\\s：:为]*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"),
        Regex("(?:水费|电费|燃气费|气费|消费金额)[\\s：:为]*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?")
    )

    private val LOW_BALANCE_REGEX = Regex(
        "(?:可用余额为?|当前余额为?|账户余额为?)[\\s：:为]*(-?[0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val TELECOM_AMOUNT_REGEX = Regex(
        "(?:已欠费|欠费|本期应付金额为?|应缴话费|应付金额为?|账单金额为?)[\\s：:为]*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val SPEND_PATTERNS = listOf(
        Regex("(?:消费|刷卡消费|网上消费|快捷支付|网上支付|扣收ETC费用|消费支出)\\s*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*(?:元|RMB)?"),
        Regex("支出\\s*(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元")
    )

    private val AUTO_DEDUCT_REGEX = Regex(
        "(?:自动收利息支出|自动扣收利息|自动扣款|贷款自动扣款|自动代扣|成功扣收)(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val DIRECT_REPAY_AMOUNT_REGEX = Regex(
        "(?:信用卡还款交易|信用卡.*?还款|于\\d{1,2}月\\d{1,2}日还款|信用卡.*?存款)(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val REMAINING_UNPAID_REGEX = Regex(
        "仍有(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?未还清"
    )

    private val DEBIT_OUTFLOW_REGEX = Regex(
        "(?:借记卡|储蓄卡|一卡通|活期账户)[^。\\n]{0,36}?(?:网上支付支取|手机银行支取(?:\\([^)]*\\))?|快捷支付支取|消费支取|POS消费|消费支出|支付宝支出|微信支出|财付通支出|快捷支付|网上支付|跨行转账|行内转账|转账支出|网银转出|汇款|支取|支出|扣款)[^0-9\\-\\n]{0,12}?(?:人民币|RMB|￥|¥)?\\s*-?([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val BANK_ACCOUNT_OUTFLOW_REGEX = Regex(
        "(?:您尾号\\d{4}(?:的)?(?:储蓄卡|借记卡)?(?:账户|卡)|您账户\\d{4}|尾号(?:为)?\\d{4}(?:的)?(?:储蓄卡|借记卡)?(?:账户|卡))[^。\\n]{0,44}?(?:完成支付宝交易|完成微信交易|完成财付通交易|完成快捷支付|完成网上支付|完成POS消费|完成消费交易|完成美团交易|完成京东交易|完成云闪付|完成转支交易|完成跨行支付|完成转账交易|快捷支付支出(?:\\([^)]*\\))?|网上支付支出(?:\\([^)]*\\))?|消费支出(?:\\([^)]*\\))?|支出\\([^)]*\\)|快捷支付|网上支付|财付通支出|支付宝支出|微信支出|跨行转账|行内转账|转账支出|网银转出|手机银行支取|支取|支出)[^0-9\\-\\n]{0,14}?(?:人民币|RMB|￥|¥)?\\s*-?([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val DEBIT_NON_SPEND_KEYWORDS = listOf(
        "信用卡", "账单", "到期还款日", "最后还款日", "还款日",
        "向您尾号", "向您账户", "向您卡", "完成转存交易",
        "短信通知服务费", "短信服务费", "账户管理费", "年费",
        "自动收利息", "自动扣收利息", "贷款自动扣款", "还贷", "借款合同",
        "收入", "转入", "工资", "代发", "存入", "结息", "利息入账", "分红", "报销",
        "理财", "基金", "定期存款", "大额存单", "朝朝宝", "余额宝转入", "零钱通转入", "申购",
        "取现", "提现", "ATM取款", "现金支取", "人民币+", "RMB+"
    )

    private val DEBIT_TRANSFER_KEYWORDS = listOf(
        "转支交易", "跨行转账", "行内转账", "转账支出", "转账交易",
        "手机银行支取", "跨行支付", "网银转出", "跨行汇款", "汇款", "转出"
    )

    private val DEBIT_CONSUMER_CHANNEL_KEYWORDS = listOf(
        "支付宝", "微信", "财付通", "快捷支付", "网上支付", "POS",
        "消费", "云闪付", "美团", "京东", "扫码", "缴费", "ETC"
    )

    private val INCOMING_CREDIT_REGEX = Regex(
        "(?:向您尾号\\d{4}账户|向您账户\\d{4}|您尾号\\d{4}账户[^。\\n]{0,20}?(?:转入|收入|转存))[^0-9\\n]{0,24}?(?:完成(?:转账|转存)交易)?(?:人民币|RMB|￥|¥)?\\s*\\+?([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
    )

    private val DEBIT_PAREN_MERCHANT_REGEX = Regex("(?:支出|消费|支付)\\(([^()]{2,20})\\)")

    private val RECHARGE_SUCCESS_REGEX = Regex(
        "(?:已成功充值|充值成功|交费成功|缴费成功)[^0-9\\n]{0,10}?(?:人民币|RMB|￥|¥)?\\s*([0-9][0-9,]*(?:\\.\\d{1,2})?)\\s*元?"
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

    /**
     * Parses raw SMS messages into structured raw bills, transactions, and repayment signals
     * (without running cross-source merge yet, so callers can combine SMS + Email cleanly).
     */
    fun extractRaw(
        messages: List<RawSmsMessage>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SmsBatchParseResult {
        val bills = mutableListOf<ParsedFinanceBill>()
        val txs = mutableListOf<ParsedFinanceTx>()
        val repayments = mutableListOf<ParsedRepaymentEvent>()
        val incomingCredits = mutableListOf<ParsedIncomingCredit>()

        for (sms in messages.sortedBy { it.dateMillis }) {
            val outcome = parseSingle(sms, zoneId)
            outcome.bill?.let { bills += it }
            outcome.billSummaryTx?.let { txs += it }
            outcome.spendTx?.let { txs += it }
            outcome.repayment?.let { repayments += it }
            outcome.incomingCredit?.let { incomingCredits += it }
        }

        return SmsBatchParseResult(
            bills = bills,
            transactions = txs,
            repayments = repayments,
            scannedCount = messages.size,
            incomingCredits = incomingCredits
        )
    }

    /**
     * Convenience wrapper for SMS-only parsing & 3-layer reconciliation (used by unit tests).
     */
    fun parseBatch(
        messages: List<RawSmsMessage>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): SmsBatchParseResult {
        val raw = extractRaw(messages, zoneId)
        val merged = FinanceCrossSourceMerger.mergeAndReconcile(
            smsBills = raw.bills,
            smsTransactions = raw.transactions,
            smsRepayments = raw.repayments,
            smsIncomingCredits = raw.incomingCredits,
            zoneId = zoneId
        )
        return SmsBatchParseResult(
            bills = merged.bills,
            transactions = merged.transactions,
            repayments = raw.repayments,
            scannedCount = raw.scannedCount,
            incomingCredits = raw.incomingCredits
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

        // 1. Explicit paid-off signal (e.g. ABC "存款147.52元...10月账单已还清", Zheshang/Ningbo "本期账单已还清")
        if (isPaidOffMessage(body)) {
            val monthHint = extractBillMonth(body, smsDate, null)
            val paidAmt = DIRECT_REPAY_AMOUNT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents) ?: 0L
            return SmsParseOutcome(
                repayment = ParsedRepaymentEvent(
                    institution = institution,
                    cardLast4 = cardLast4,
                    amountCents = paidAmt,
                    eventTime = sms.dateMillis,
                    billMonthHint = monthHint,
                    kind = RepaymentKind.EXPLICIT_PAID_OFF,
                    sourceLabel = "已还清短信"
                )
            )
        }

        // 2. Auto-deduction / automatic loan interest payment (e.g. 浙江农信 "您2356账户21日01:10自动收利息支出2049.10")
        AUTO_DEDUCT_REGEX.find(body)?.let { match ->
            val amt = parseAmountCents(match.groupValues[1])
            if (amt != null && amt > 0L && !body.contains("将于")) {
                return SmsParseOutcome(
                    repayment = ParsedRepaymentEvent(
                        institution = institution,
                        cardLast4 = cardLast4,
                        amountCents = amt,
                        eventTime = sms.dateMillis,
                        kind = RepaymentKind.AUTO_DEDUCT,
                        sourceLabel = "自动扣款核销"
                    )
                )
            }
        }

        // 3. Direct partial or full credit-card repayment / deposit (e.g. Ningbo "还款人民币6800.00元，本期人民币账单仍有37.73元未还清")
        if (isDirectRepaymentMessage(body)) {
            val amt = DIRECT_REPAY_AMOUNT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents) ?: 0L
            val remaining = REMAINING_UNPAID_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
            if (amt > 0L || remaining != null) {
                return SmsParseOutcome(
                    repayment = ParsedRepaymentEvent(
                        institution = institution,
                        cardLast4 = cardLast4,
                        amountCents = amt,
                        remainingCents = remaining,
                        eventTime = sms.dateMillis,
                        kind = RepaymentKind.DIRECT_REPAYMENT,
                        sourceLabel = "还款已核销"
                    )
                )
            }
        }

        // 4. Recharge / utility payment success (e.g. China Telecom "您已成功充值50.0元")
        RECHARGE_SUCCESS_REGEX.find(body)?.let { match ->
            val amt = parseAmountCents(match.groupValues[1]) ?: 0L
            return SmsParseOutcome(
                repayment = ParsedRepaymentEvent(
                    institution = institution,
                    cardLast4 = cardLast4,
                    amountCents = amt,
                    eventTime = sms.dateMillis,
                    kind = RepaymentKind.EXPLICIT_PAID_OFF,
                    sourceLabel = "已充值/缴费核销"
                )
            )
        }

        // 4b. Incoming bank account transfer / credit (used strictly to cancel paired own-account self-transfers)
        if (isBankInstitution(institution) && !body.contains("信用卡") && !body.contains("交易人民币-") &&
            (body.contains("向您尾号") || body.contains("向您账户") || body.contains("完成转存交易") || body.contains("转入"))
        ) {
            val amt = INCOMING_CREDIT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
            if (amt != null && amt > 0L) {
                return SmsParseOutcome(
                    incomingCredit = ParsedIncomingCredit(
                        amountCents = amt,
                        eventTime = sms.dateMillis,
                        cardLast4 = cardLast4
                    )
                )
            }
        }

        // 5. Debit card / bank account outflow:
        //    - Serves BOTH as L3 cross-bank repayment candidate (reconciliation)
        //    - AND as DEBIT_SPEND / DEBIT_TRANSFER transaction (FinanceCrossSourceMerger automatically drops
        //      any debit outflow that was actually used to repay a credit card or loan bill!).
        if (isBankInstitution(institution) && isDebitOutflowMessage(body)) {
            val amt = (DEBIT_OUTFLOW_REGEX.find(body) ?: BANK_ACCOUNT_OUTFLOW_REGEX.find(body))
                ?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
            if (amt != null && amt > 0L) {
                val txType = classifyDebitTxType(body)
                val merchant = extractDebitChannelOrMerchant(body, txType)
                val txMonth = YearMonth.from(smsDate).toString()
                val fiveMinBucket = sms.dateMillis / 300_000L
                val dedupKey = "debit|${txType.code}|$institution|${cardLast4.orEmpty()}|$amt|$fiveMinBucket"
                val summaryPrefix = if (txType == SmsTxType.DEBIT_TRANSFER) "储蓄卡转账" else "储蓄卡"
                val debitTx = ParsedFinanceTx(
                    dedupKey = dedupKey,
                    sourceId = sms.id,
                    bankName = institution,
                    cardLast4 = cardLast4,
                    amountCents = amt,
                    txTime = sms.dateMillis,
                    txMonth = txMonth,
                    txType = txType,
                    source = FinanceDataSource.SMS,
                    summary = "$summaryPrefix · $merchant ${formatYuanPlain(amt)}元",
                    merchant = merchant
                )
                val repaymentCandidate = if (amt >= 100L) {
                    ParsedRepaymentEvent(
                        institution = null,
                        cardLast4 = cardLast4,
                        amountCents = amt,
                        eventTime = sms.dateMillis,
                        kind = RepaymentKind.CROSS_BANK_DEBIT,
                        sourceLabel = "借记卡同额支取核销",
                        linkedDebitTxKey = dedupKey
                    )
                } else {
                    null
                }
                return SmsParseOutcome(spendTx = debitTx, repayment = repaymentCandidate)
            }
            return SmsParseOutcome()
        }

        // 5. Credit card bill
        if (isCreditCardBank(institution) && isCreditCardBillMessage(body)) {
            val amountCents = extractFirstAmount(body, CC_BILL_AMOUNT_PATTERNS)
            val dueDate = extractDueDate(body, smsDate)
            if (amountCents != null && amountCents > 0L && (dueDate != null || body.contains("到期还款日"))) {
                val billMonth = extractBillMonth(body, smsDate, dueDate)
                    ?: YearMonth.from(dueDate?.minusMonths(1) ?: smsDate).toString()
                val minPayCents = MIN_PAY_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
                val isRemainingOnly = body.contains("还需还款") || body.contains("剩余未还") || body.contains("未还金额")
                val statementDay = CreditCardCycleCalculator.extractStatementDayFromText(body)
                val dedupKey = "bill|${BillCategory.CREDIT_CARD.code}|$institution|${cardLast4.orEmpty()}|$billMonth"
                val bill = ParsedFinanceBill(
                    dedupKey = dedupKey,
                    sourceId = sms.id,
                    sourceDate = sms.dateMillis,
                    category = BillCategory.CREDIT_CARD,
                    institution = institution,
                    cardLast4 = cardLast4,
                    amountCents = amountCents,
                    minPayCents = minPayCents,
                    dueDate = dueDate,
                    billMonth = billMonth,
                    source = FinanceDataSource.SMS,
                    rawSnippet = snippet,
                    isRemainingUpdateOnly = isRemainingOnly,
                    statementDay = statementDay
                )
                val summaryTx = if (!isRemainingOnly || body.contains("本期账单")) {
                    ParsedFinanceTx(
                        dedupKey = "bill_sum|$institution|${cardLast4.orEmpty()}|$billMonth",
                        sourceId = sms.id,
                        bankName = institution,
                        cardLast4 = cardLast4,
                        amountCents = amountCents,
                        txTime = sms.dateMillis,
                        txMonth = billMonth,
                        txType = SmsTxType.BILL_SUMMARY,
                        source = FinanceDataSource.SMS,
                        summary = "${billMonth.substring(5)}月信用卡账单"
                    )
                } else {
                    null
                }
                return SmsParseOutcome(bill = bill, billSummaryTx = summaryTx)
            }
        }

        // 6. Loan / consumer credit (rural bank interest, CMB loan deduction, Huabei, Baitiao, Douyin Yuefu, 1688)
        if (isLoanOrCreditLineBill(institution, body)) {
            val amountCents = LOAN_AMOUNT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
            val dueDate = extractDueDate(body, smsDate)
            if (amountCents != null && amountCents > 0L && dueDate != null) {
                val billMonth = extractBillMonth(body, smsDate, dueDate)
                    ?: YearMonth.from(dueDate).toString()
                val dedupKey = "bill|${BillCategory.LOAN.code}|$institution|${cardLast4.orEmpty()}|$billMonth"
                return SmsParseOutcome(
                    bill = ParsedFinanceBill(
                        dedupKey = dedupKey,
                        sourceId = sms.id,
                        sourceDate = sms.dateMillis,
                        category = BillCategory.LOAN,
                        institution = institution,
                        cardLast4 = cardLast4,
                        amountCents = amountCents,
                        dueDate = dueDate,
                        billMonth = billMonth,
                        source = FinanceDataSource.SMS,
                        rawSnippet = snippet
                    )
                )
            }
        }

        // 7. Utilities (water, gas, electricity)
        if (isUtilityBill(institution, body)) {
            val dueDate = extractDueDate(body, smsDate)
            val arrears = extractFirstAmount(body, UTILITY_AMOUNT_PATTERNS)
            val lowBalance = if (body.contains("低于") || body.contains("余额不足") || body.contains("及时充值")) {
                LOW_BALANCE_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseSignedCents)
            } else {
                null
            }
            val amountCents = arrears ?: lowBalance?.let { kotlin.math.abs(it) } ?: 0L
            val isUrgentLowBalance = lowBalance != null && arrears == null
            if (dueDate != null || (amountCents > 0L && (body.contains("欠费") || isUrgentLowBalance || body.contains("交清")))) {
                val billMonth = YearMonth.from(dueDate ?: smsDate).toString()
                val dedupKey = "bill|${BillCategory.UTILITY.code}|$institution|$billMonth"
                return SmsParseOutcome(
                    bill = ParsedFinanceBill(
                        dedupKey = dedupKey,
                        sourceId = sms.id,
                        sourceDate = sms.dateMillis,
                        category = BillCategory.UTILITY,
                        institution = institution,
                        amountCents = amountCents,
                        dueDate = dueDate,
                        billMonth = billMonth,
                        source = FinanceDataSource.SMS,
                        rawSnippet = snippet
                    )
                )
            }
        }

        // 8. Telecom arrears / bills
        if (isTelecomBill(institution, body)) {
            val amountCents = TELECOM_AMOUNT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents)
            val dueDate = extractDueDate(body, smsDate)
            if (amountCents != null && amountCents > 0L) {
                val billMonth = YearMonth.from(dueDate ?: smsDate).toString()
                val dedupKey = "bill|${BillCategory.TELECOM.code}|$institution|$billMonth"
                return SmsParseOutcome(
                    bill = ParsedFinanceBill(
                        dedupKey = dedupKey,
                        sourceId = sms.id,
                        sourceDate = sms.dateMillis,
                        category = BillCategory.TELECOM,
                        institution = institution,
                        amountCents = amountCents,
                        dueDate = dueDate,
                        billMonth = billMonth,
                        source = FinanceDataSource.SMS,
                        rawSnippet = snippet
                    )
                )
            }
        }

        // 9. Cloud / Domain / Membership expiry renewal
        if (isCloudOrMembershipRenewal(institution, body)) {
            val dueDate = extractDueDate(body, smsDate)
            val amountCents = LOAN_AMOUNT_REGEX.find(body)?.groupValues?.getOrNull(1)?.let(::parseAmountCents) ?: 0L
            if (dueDate != null || (body.contains("已产生欠费") && amountCents > 0L)) {
                val billMonth = YearMonth.from(dueDate ?: smsDate).toString()
                val cat = if (institution in setOf("腾讯云", "阿里云") || body.contains("域名") || body.contains("服务器")) {
                    BillCategory.DOMAIN_CLOUD
                } else {
                    BillCategory.MEMBERSHIP
                }
                val dedupKey = "bill|${cat.code}|$institution|${dueDate ?: billMonth}"
                return SmsParseOutcome(
                    bill = ParsedFinanceBill(
                        dedupKey = dedupKey,
                        sourceId = sms.id,
                        sourceDate = sms.dateMillis,
                        category = cat,
                        institution = institution,
                        amountCents = amountCents,
                        dueDate = dueDate,
                        billMonth = billMonth,
                        source = FinanceDataSource.SMS,
                        rawSnippet = snippet
                    )
                )
            }
        }

        // 10. Credit card individual spend transaction (fixed: no longer rejected by Ningbo footer "查账还款更方便")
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
                    spendTx = ParsedFinanceTx(
                        dedupKey = dedupKey,
                        sourceId = sms.id,
                        bankName = institution,
                        cardLast4 = cardLast4,
                        amountCents = amountCents,
                        txTime = sms.dateMillis,
                        txMonth = txMonth,
                        txType = SmsTxType.SPEND,
                        source = FinanceDataSource.SMS,
                        summary = label
                    )
                )
            }
        }

        return SmsParseOutcome()
    }

    private fun isNoise(body: String): Boolean {
        if (ABSOLUTE_NOISE_KEYWORDS.any { body.contains(it, ignoreCase = true) }) {
            return true
        }
        // Genuine credit card bills (e.g. CITIC Huawei Card) often append installment promo / unsubscribe footers;
        // never let promo/unsubscribe footers kill a real statement with 本期账单 + 还款日 + amount!
        val isRealBill = (body.contains("本期账单") || body.contains("月账单")) &&
            (body.contains("最后还款日") || body.contains("到期还款日") || body.contains("还款日")) &&
            (body.contains("元") || body.contains("人民币"))
        if (isRealBill) return false

        if (PROMO_NOISE_KEYWORDS.any { body.contains(it, ignoreCase = true) }) {
            return true
        }
        if ((body.contains("办理分期") || body.contains("账单分期") || body.contains("专享分期") || body.contains("消费延期")) &&
            !body.contains("到期还款日") && !body.contains("应还款额")
        ) {
            return true
        }
        if (body.contains("限时优惠")) {
            return true
        }
        return false
    }

    private fun isPaidOffMessage(body: String): Boolean {
        if (body.contains("前还清") || body.contains("前请还清") || body.contains("尽快还清") ||
            body.contains("及时还清") || body.contains("未还清")
        ) {
            return false
        }
        return PAID_OFF_PATTERNS.any { body.contains(it) }
    }

    private fun isDirectRepaymentMessage(body: String): Boolean {
        if (body.contains("到期还款日") || body.contains("请按时还款") || body.contains("请及时还款") ||
            body.contains("请尽快还款") || body.contains("查账还款更方便") || body.contains("已开通")
        ) {
            return false
        }
        return body.contains("信用卡还款") ||
            body.contains("的信用卡还款") ||
            body.contains("未还清") ||
            (body.contains("信用卡") && body.contains("存款"))
    }

    private fun isCreditCardBank(institution: String): Boolean = institution in CREDIT_CARD_BANKS

    private fun isBankInstitution(institution: String): Boolean =
        institution in CREDIT_CARD_BANKS ||
            institution == "浙江农信" ||
            institution.contains("银行") ||
            institution.contains("农商") ||
            institution.contains("农信")

    private fun isDebitOutflowMessage(body: String): Boolean {
        if (DEBIT_NON_SPEND_KEYWORDS.any { body.contains(it, ignoreCase = true) }) return false
        if (body.contains("将于") || body.contains("存入足额") || body.contains("存入足够")) return false
        // ABC "完成...交易人民币" format uses explicit minus sign "-" for outflows; positive amount without "-" is incoming!
        if (body.contains("交易人民币") && !body.contains("交易人民币-")) return false
        val hasDebitContainer = body.contains("借记卡") ||
            body.contains("储蓄卡") ||
            body.contains("一卡通") ||
            body.contains("活期账户") ||
            body.contains("您尾号") ||
            body.contains("您账户") ||
            body.contains("尾号")
        if (!hasDebitContainer) return false
        val hasOutflowVerb = body.contains("支取") ||
            body.contains("支出") ||
            body.contains("消费") ||
            body.contains("快捷支付") ||
            body.contains("网上支付") ||
            body.contains("完成支付宝交易") ||
            body.contains("完成微信交易") ||
            body.contains("完成财付通交易") ||
            body.contains("完成转支交易") ||
            body.contains("完成转账交易") ||
            body.contains("完成跨行支付") ||
            body.contains("跨行转账") ||
            body.contains("行内转账") ||
            body.contains("网银转出") ||
            body.contains("汇款") ||
            body.contains("扣款")
        return hasOutflowVerb
    }

    private fun classifyDebitTxType(body: String): SmsTxType {
        // BOC "手机银行支取" (including "手机银行支取(跨行支付)") is always a mobile-banking transfer, not retail spend
        if (body.contains("手机银行支取")) return SmsTxType.DEBIT_TRANSFER
        val hasConsumerChannel = DEBIT_CONSUMER_CHANNEL_KEYWORDS.any { body.contains(it, ignoreCase = true) }
        val hasTransferVerb = DEBIT_TRANSFER_KEYWORDS.any { body.contains(it, ignoreCase = true) }
        return if (hasTransferVerb && !hasConsumerChannel) {
            SmsTxType.DEBIT_TRANSFER
        } else {
            SmsTxType.DEBIT_SPEND
        }
    }

    private fun extractDebitChannelOrMerchant(body: String, txType: SmsTxType): String {
        if (body.contains("手机银行支取") && body.contains("跨行支付")) return "手机银行跨行转账"
        DEBIT_PAREN_MERCHANT_REGEX.find(body)?.groupValues?.getOrNull(1)?.trim()?.let { inside ->
            if (inside.isNotBlank() && !inside.contains("人民币")) return inside
        }
        return when {
            body.contains("支付宝") -> "支付宝"
            body.contains("微信") -> "微信支付"
            body.contains("财付通") -> "财付通"
            body.contains("美团") -> "美团"
            body.contains("京东") -> "京东"
            body.contains("ETC", ignoreCase = true) -> "ETC"
            body.contains("云闪付") -> "云闪付"
            body.contains("POS", ignoreCase = true) -> "POS消费"
            body.contains("网上支付") -> "网上支付"
            body.contains("快捷支付") -> "快捷支付"
            body.contains("跨行转账") -> "跨行转账"
            body.contains("行内转账") -> "行内转账"
            body.contains("转支") || body.contains("转账") -> "转账支出"
            body.contains("手机银行") -> "手机银行转出"
            body.contains("汇款") -> "汇款转出"
            txType == SmsTxType.DEBIT_TRANSFER -> "银行转账"
            else -> "储蓄卡消费"
        }
    }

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
            (body.contains("本期账单") && (body.contains("还款日") || body.contains("元"))) ||
            (body.contains("月账单") && body.contains("还款日"))
        return hasCardOrStatement && hasBillSignal
    }

    private fun isLoanOrCreditLineBill(institution: String, body: String): Boolean {
        if (institution in setOf("花呗", "京东白条", "抖音月付", "1688诚e赊")) {
            return (body.contains("账单") || body.contains("待还") || body.contains("应还")) &&
                (body.contains("还款日") || body.contains("前还清") || body.contains("前还款"))
        }
        // CMB personal loan scheduled auto-deduction reminder
        if (body.contains("将于") && body.contains("扣款") && body.contains("存入足够资金")) {
            return true
        }
        val isLoan = body.contains("借款合同") || body.contains("应付利息") ||
            body.contains("房贷") || body.contains("车贷") || body.contains("贷款")
        val hasDue = body.contains("存入足额") || body.contains("存入足够") || body.contains("应还") || body.contains("应付利息")
        return isLoan && hasDue
    }

    private fun isUtilityBill(institution: String, body: String): Boolean {
        val isUtilEntity = institution.contains("水务") || institution.contains("自来水") ||
            institution.contains("燃气") || institution.contains("电力") || institution == "国家电网"
        if (!isUtilEntity) return false
        // Skip informational monthly statement where prepaid already covered full electricity bill
        if (body.contains("预收已抵扣") && !body.contains("已低于") && !body.contains("欠费")) return false
        return body.contains("水费") || body.contains("电费") || body.contains("天然气") ||
            body.contains("燃气") || body.contains("欠费") || body.contains("可用余额") ||
            body.contains("智能交费")
    }

    private fun isTelecomBill(institution: String, body: String): Boolean {
        if (institution !in setOf("中国电信", "中国移动", "中国联通")) return false
        return body.contains("已欠费") || body.contains("欠费停机") ||
            body.contains("本期应付金额") || body.contains("应缴话费")
    }

    private fun isCloudOrMembershipRenewal(institution: String, body: String): Boolean {
        if (institution in setOf("腾讯云", "阿里云")) {
            return (body.contains("到期") && body.contains("续费")) || body.contains("已产生欠费")
        }
        return (body.contains("会员") || body.contains("域名") || body.contains("订阅")) &&
            body.contains("到期") && body.contains("续费")
    }

    private fun isCreditCardSpendMessage(body: String): Boolean {
        if (DEBIT_ONLY_KEYWORDS.any { body.contains(it) }) return false
        // Strip harmless footer promo text (e.g. Ningbo Bank "查账还款更方便") before checking exclusions
        val coreBody = body
            .replace("查账还款更方便", "")
            .replace("还款更方便", "")
        if (coreBody.contains("账单") || coreBody.contains("到期还款日") || coreBody.contains("最后还款日") ||
            coreBody.contains("信用卡还款") || coreBody.contains("的信用卡还款") || coreBody.contains("入账") ||
            coreBody.contains("存款") || coreBody.contains("已开通") || coreBody.contains("核对") ||
            coreBody.contains("申请消费分期")
        ) {
            return false
        }
        val mentionsCreditCard = coreBody.contains("信用卡")
        val hasSpendVerb = coreBody.contains("消费") || coreBody.contains("刷卡") ||
            coreBody.contains("扣收ETC费用") || coreBody.contains("快捷支付") || coreBody.contains("网上支付")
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

        val fallbackSig = signatures.firstOrNull { sig ->
            sig.contains("银行") || sig.contains("水务") || sig.contains("燃气") ||
                sig.contains("电力") || sig.contains("农信") || sig.contains("农商")
        }
        if (fallbackSig != null) return fallbackSig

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

    internal fun normalizeInstitution(raw: String): String? = when {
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
        raw.contains("浙江农信") || raw.contains("仙居农商") -> "浙江农信"
        raw.contains("农商") -> raw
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

    private fun parseSignedCents(raw: String): Long? {
        val cleaned = raw.replace(",", "").trim()
        val value = cleaned.toDoubleOrNull() ?: return null
        if (kotlin.math.abs(value) > 1_000_000.0) return null
        return (value * 100.0).roundToLong()
    }

    private fun sanitizeSnippet(body: String): String {
        val compact = body.replace(Regex("\\s+"), " ").trim()
        return if (compact.length > 140) compact.take(137) + "..." else compact
    }
}
