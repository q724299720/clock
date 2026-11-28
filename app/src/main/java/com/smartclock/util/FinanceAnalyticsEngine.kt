package com.smartclock.util

import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.SmsTransaction
import com.smartclock.domain.model.SmsTxType
import com.smartclock.domain.model.approximateCnyCents
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale

// --- #1: Unbilled Spend + 30-Day Cashflow Forecast ---

data class UnbilledCardEstimate(
    val bankName: String,
    val cardLast4: String?,
    val sinceDate: LocalDate,
    val nextStatementDate: LocalDate,
    val estimatedDueDate: LocalDate,
    val unbilledCents: Long,
    val txCount: Int
)

data class CashflowBucket(
    val label: String,
    val totalCnyCents: Long,
    val billCount: Int,
    val bills: List<SmsBill>
)

data class CashflowForecastInsight(
    val buckets: List<CashflowBucket> = emptyList(),
    val total30dCnyCents: Long = 0L,
    val total30dBillCount: Int = 0,
    val unbilledCards: List<UnbilledCardEstimate> = emptyList(),
    val unbilledTotalCents: Long = 0L
)

// --- #2: All-In Bill Category Breakdown (Flexible vs Fixed) ---

enum class AllInSpendGroup(val label: String, val isFixed: Boolean) {
    CREDIT_CARD("信用卡账单", false),
    LOAN("贷款与利息", true),
    UTILITY("水电燃气", true),
    TELECOM("话费宽带", true),
    SUBSCRIPTION("会员与域名", true)
}

data class AllInCategoryRow(
    val group: AllInSpendGroup,
    val totalCnyCents: Long,
    val count: Int,
    val sharePct: Float
)

data class AllInSpendBreakdown(
    val periodLabel: String = "",
    val totalCnyCents: Long = 0L,
    val flexibleCents: Long = 0L,
    val fixedCents: Long = 0L,
    val rows: List<AllInCategoryRow> = emptyList()
)

// --- #3: Top 5 Large Transactions + Amount Bucket Distribution ---

data class AmountBucketRow(
    val label: String,
    val txCount: Int,
    val totalCents: Long,
    val amountSharePct: Float
)

data class SpendDistributionInsight(
    val topTransactions: List<SmsTransaction> = emptyList(),
    val buckets: List<AmountBucketRow> = emptyList()
)

// --- #4: Itemized Spend vs Monthly Statement Coverage Diagnosis ---

data class CoverageDiagnosis(
    val itemizedSpendCents: Long = 0L,
    val billSummaryCents: Long = 0L,
    val smartMergedTotalCents: Long = 0L,
    val itemizedBanks: List<String> = emptyList(),
    val billOnlyBanks: List<String> = emptyList()
) {
    val hasGap: Boolean get() = billOnlyBanks.isNotEmpty() && smartMergedTotalCents > itemizedSpendCents
}

// --- #6: Monthly Budget Pace ---

enum class BudgetHealth {
    UNSET,
    HEALTHY,
    FAST_PACE,
    OVER_BUDGET
}

data class BudgetPaceStatus(
    val budgetCents: Long = 0L,
    val spentCents: Long = 0L,
    val usedPct: Int = 0,
    val monthElapsedPct: Int? = null,
    val remainingCents: Long = 0L,
    val health: BudgetHealth = BudgetHealth.UNSET
)

// --- #7a: Offline Rule-Based Spend Scene Classification ---

enum class SpendSceneCategory(val label: String) {
    DINING("餐饮与生鲜"),
    TRANSPORT("交通与ETC"),
    SHOPPING("网购与日用"),
    UTILITY_TELECOM("水电与通信"),
    CLOUD_SUBSCRIPTION("云服务与订阅"),
    PAYMENT_CHANNEL("快捷/扫码支付"),
    OTHER("其他消费")
}

data class SpendSceneRow(
    val scene: SpendSceneCategory,
    val txCount: Int,
    val totalCents: Long,
    val sharePct: Float
)

// --- #7b: Global Finance Search & Aggregation ---

data class FinanceSearchResult(
    val query: String = "",
    val matchedTxs: List<SmsTransaction> = emptyList(),
    val matchedTxTotalCents: Long = 0L,
    val matchedBills: List<SmsBill> = emptyList(),
    val matchedBillTotalCnyCents: Long = 0L
) {
    val totalMatchCount: Int get() = matchedTxs.size + matchedBills.size
}

object FinanceAnalyticsEngine {

    fun computeCashflowAndUnbilled(
        bills: List<SmsBill>,
        spendTxs: List<SmsTransaction>,
        cardAdvices: List<CreditCardCycleAdvice>,
        today: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): CashflowForecastInsight {
        val upcoming = bills
            .filter { !it.isPaid && !it.isDismissed && it.dueDate != null }
            .filter { bill ->
                val due = bill.dueDate!!
                !due.isBefore(today.minusDays(3)) && !due.isAfter(today.plusDays(30))
            }
            .sortedBy { it.dueDate }

        val week1 = upcoming.filter { !it.dueDate!!.isAfter(today.plusDays(6)) }
        val week2 = upcoming.filter { it.dueDate!!.isAfter(today.plusDays(6)) && !it.dueDate.isAfter(today.plusDays(14)) }
        val week34 = upcoming.filter { it.dueDate!!.isAfter(today.plusDays(14)) }

        fun makeBucket(label: String, list: List<SmsBill>): CashflowBucket = CashflowBucket(
            label = label,
            totalCnyCents = list.sumOf { approximateCnyCents(it.effectiveDueCents, it.currency) },
            billCount = list.size,
            bills = list
        )

        val buckets = listOf(
            makeBucket("近 7 天", week1),
            makeBucket("8–14 天", week2),
            makeBucket("15–30 天", week34)
        ).filter { it.billCount > 0 }

        val total30dCents = upcoming.sumOf { approximateCnyCents(it.effectiveDueCents, it.currency) }

        val unbilledCards = cardAdvices.mapNotNull { advice ->
            val afterDate = advice.lastStatementDate
            val cardTxs = spendTxs.filter { tx ->
                tx.txType == SmsTxType.SPEND &&
                    tx.currency == "CNY" &&
                    tx.bankName == advice.bankName &&
                    run {
                        val txDate = Instant.ofEpochMilli(tx.txTime).atZone(zoneId).toLocalDate()
                        txDate.isAfter(afterDate) && !txDate.isAfter(today)
                    }
            }
            if (cardTxs.isEmpty()) return@mapNotNull null
            UnbilledCardEstimate(
                bankName = advice.bankName,
                cardLast4 = advice.cardLast4,
                sinceDate = afterDate,
                nextStatementDate = advice.nextStatementDate,
                estimatedDueDate = advice.estimatedDueDate,
                unbilledCents = cardTxs.sumOf { it.amountCents },
                txCount = cardTxs.size
            )
        }.sortedByDescending { it.unbilledCents }

        return CashflowForecastInsight(
            buckets = buckets,
            total30dCnyCents = total30dCents,
            total30dBillCount = upcoming.size,
            unbilledCards = unbilledCards,
            unbilledTotalCents = unbilledCards.sumOf { it.unbilledCents }
        )
    }

    fun computeAllInBreakdown(
        bills: List<SmsBill>,
        selectedMonth: String?,
        today: LocalDate
    ): AllInSpendBreakdown {
        val cutoffMonth = YearMonth.from(today).minusMonths(11).toString()
        val scoped = bills.filter { bill ->
            if (bill.isDismissed || bill.amountCents <= 0L) return@filter false
            if (selectedMonth != null) {
                bill.billMonth == selectedMonth
            } else {
                bill.billMonth >= cutoffMonth
            }
        }
        val periodLabel = if (selectedMonth != null) {
            val p = selectedMonth.split("-")
            if (p.size == 2) "${p[0]}年${p[1].toIntOrNull() ?: p[1]}月" else selectedMonth
        } else {
            "近 12 个月"
        }
        if (scoped.isEmpty()) return AllInSpendBreakdown(periodLabel = periodLabel)

        val grouped = scoped.groupBy { bill ->
            when (bill.category) {
                BillCategory.CREDIT_CARD -> AllInSpendGroup.CREDIT_CARD
                BillCategory.LOAN -> AllInSpendGroup.LOAN
                BillCategory.UTILITY -> AllInSpendGroup.UTILITY
                BillCategory.TELECOM -> AllInSpendGroup.TELECOM
                BillCategory.MEMBERSHIP, BillCategory.DOMAIN_CLOUD -> AllInSpendGroup.SUBSCRIPTION
            }
        }
        val totalCny = scoped.sumOf { approximateCnyCents(it.amountCents, it.currency) }.coerceAtLeast(1L)
        val rows = grouped.entries.map { (group, list) ->
            val sum = list.sumOf { approximateCnyCents(it.amountCents, it.currency) }
            AllInCategoryRow(
                group = group,
                totalCnyCents = sum,
                count = list.size,
                sharePct = (sum * 100f / totalCny).coerceIn(0f, 100f)
            )
        }.sortedByDescending { it.totalCnyCents }

        val flexible = rows.filter { !it.group.isFixed }.sumOf { it.totalCnyCents }
        val fixed = rows.filter { it.group.isFixed }.sumOf { it.totalCnyCents }
        return AllInSpendBreakdown(
            periodLabel = periodLabel,
            totalCnyCents = flexible + fixed,
            flexibleCents = flexible,
            fixedCents = fixed,
            rows = rows
        )
    }

    fun computeSpendDistribution(transactions: List<SmsTransaction>): SpendDistributionInsight {
        val cnyTxs = transactions.filter { it.currency == "CNY" && it.amountCents > 0L }
        if (cnyTxs.isEmpty()) return SpendDistributionInsight()

        val top5 = cnyTxs.sortedByDescending { it.amountCents }.take(5)
        val total = cnyTxs.sumOf { it.amountCents }.coerceAtLeast(1L)

        val defs = listOf(
            "< ¥100 小额高频" to { c: Long -> c < 10_000L },
            "¥100–500 日常" to { c: Long -> c in 10_000L until 50_000L },
            "¥500–2000 中额" to { c: Long -> c in 50_000L until 200_000L },
            "≥ ¥2000 大额" to { c: Long -> c >= 200_000L }
        )
        val buckets = defs.map { (label, pred) ->
            val matched = cnyTxs.filter { pred(it.amountCents) }
            val sum = matched.sumOf { it.amountCents }
            AmountBucketRow(
                label = label,
                txCount = matched.size,
                totalCents = sum,
                amountSharePct = (sum * 100f / total).coerceIn(0f, 100f)
            )
        }.filter { it.txCount > 0 }

        return SpendDistributionInsight(topTransactions = top5, buckets = buckets)
    }

    fun computeCoverageDiagnosis(
        allSpendTxs: List<SmsTransaction>,
        allBillSummaryTxs: List<SmsTransaction>,
        selectedMonth: String?
    ): CoverageDiagnosis {
        val spendScoped = allSpendTxs.filter {
            it.currency == "CNY" && (selectedMonth == null || it.txMonth == selectedMonth)
        }
        val billScoped = allBillSummaryTxs.filter {
            it.currency == "CNY" && (selectedMonth == null || it.txMonth == selectedMonth)
        }
        val spendByBank = spendScoped.groupBy { it.bankName }.mapValues { it.value.sumOf { tx -> tx.amountCents } }
        val billByBank = billScoped.groupBy { it.bankName }.mapValues { it.value.sumOf { tx -> tx.amountCents } }

        val itemizedTotal = spendByBank.values.sum()
        val billTotal = billByBank.values.sum()
        val billOnlyBanks = billByBank.keys.filter { it !in spendByBank }.sorted()
        val missingFromSpend = billOnlyBanks.sumOf { billByBank[it] ?: 0L }

        return CoverageDiagnosis(
            itemizedSpendCents = itemizedTotal,
            billSummaryCents = billTotal,
            smartMergedTotalCents = itemizedTotal + missingFromSpend,
            itemizedBanks = spendByBank.keys.sorted(),
            billOnlyBanks = billOnlyBanks
        )
    }

    fun computeBudgetPace(
        budgetCents: Long,
        spentCents: Long,
        selectedMonth: String?,
        today: LocalDate
    ): BudgetPaceStatus {
        if (budgetCents <= 0L) {
            return BudgetPaceStatus(budgetCents = 0L, spentCents = spentCents, health = BudgetHealth.UNSET)
        }
        val usedPct = ((spentCents * 100.0) / budgetCents).toInt().coerceAtLeast(0)
        val remaining = budgetCents - spentCents
        val currentYmStr = YearMonth.from(today).toString()
        val elapsedPct = if (selectedMonth == currentYmStr) {
            ((today.dayOfMonth * 100.0) / today.lengthOfMonth()).toInt().coerceIn(1, 100)
        } else {
            null
        }
        val health = when {
            spentCents > budgetCents -> BudgetHealth.OVER_BUDGET
            elapsedPct != null && usedPct > elapsedPct + 15 -> BudgetHealth.FAST_PACE
            else -> BudgetHealth.HEALTHY
        }
        return BudgetPaceStatus(
            budgetCents = budgetCents,
            spentCents = spentCents,
            usedPct = usedPct,
            monthElapsedPct = elapsedPct,
            remainingCents = remaining,
            health = health
        )
    }

    fun classifySpendScene(tx: SmsTransaction): SpendSceneCategory {
        val text = "${tx.merchant.orEmpty()} ${tx.summary}".lowercase(Locale.US)
        return when {
            containsAny(text, "etc", "高速", "滴滴", "出行", "高德", "打车", "加油", "中石化", "中石油", "充电", "特来电", "星星充电", "12306", "铁路", "航空", "机票", "地铁", "公交", "停车", "泊车", "哈啰") ->
                SpendSceneCategory.TRANSPORT

            containsAny(text, "美团外卖", "饿了么", "瑞幸", "星巴克", "肯德基", "麦当劳", "必胜客", "霸王茶姬", "喜茶", "奈雪", "蜜雪", "餐饮", "饭店", "火锅", "烧烤", "奶茶", "咖啡", "烘焙", "面包", "便利店", "超市", "盒马", "山姆", "叮咚", "朴朴", "菜场", "生鲜") ->
                SpendSceneCategory.DINING

            containsAny(text, "阿里云", "腾讯云", "华为云", "cloudflare", "godaddy", "namecheap", "openai", "claude", "github", "cursor", "wps", "会员", "订阅", "域名", "icloud", "apple.com/bill", "百度网盘", "netflix", "spotify") ->
                SpendSceneCategory.CLOUD_SUBSCRIPTION

            containsAny(text, "供电", "电费", "电力", "水务", "水费", "燃气", "华润", "港华", "电信", "移动", "联通", "话费", "宽带", "物业") ->
                SpendSceneCategory.UTILITY_TELECOM

            containsAny(text, "淘宝", "天猫", "京东", "拼多多", "抖音", "快手", "小红书", "唯品会", "苏宁", "小米", "华为商城", "商城", "百货", "药房", "医院", "医疗", "美团") ->
                SpendSceneCategory.SHOPPING

            containsAny(text, "支付宝", "财付通", "微信", "云闪付", "快捷支付", "网上支付", "网上消费", "银联") ->
                SpendSceneCategory.PAYMENT_CHANNEL

            else -> SpendSceneCategory.OTHER
        }
    }

    fun computeSceneBreakdown(transactions: List<SmsTransaction>): List<SpendSceneRow> {
        val cnyTxs = transactions.filter { it.currency == "CNY" && it.amountCents > 0L }
        if (cnyTxs.isEmpty()) return emptyList()
        val total = cnyTxs.sumOf { it.amountCents }.coerceAtLeast(1L)
        return cnyTxs
            .groupBy { classifySpendScene(it) }
            .entries
            .map { (scene, list) ->
                val sum = list.sumOf { it.amountCents }
                SpendSceneRow(
                    scene = scene,
                    txCount = list.size,
                    totalCents = sum,
                    sharePct = (sum * 100f / total).coerceIn(0f, 100f)
                )
            }
            .sortedByDescending { it.totalCents }
    }

    fun searchFinanceRecords(
        query: String,
        allTransactions: List<SmsTransaction>,
        allBills: List<SmsBill>
    ): FinanceSearchResult {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return FinanceSearchResult()
        val qLower = trimmed.lowercase(Locale.US)

        // Optional numeric threshold shorthand like ">1000" or ">=500"
        val thresholdYuan = Regex("^>=?\\s*([0-9]+(?:\\.[0-9]+)?)$").matchEntire(trimmed)
            ?.groupValues?.getOrNull(1)?.toDoubleOrNull()
        val thresholdCents = thresholdYuan?.let { (it * 100).toLong() }

        val matchedTxs = allTransactions.filter { tx ->
            if (thresholdCents != null) {
                tx.amountCents >= thresholdCents
            } else {
                val amtStr = String.format(Locale.US, "%.2f", tx.amountCents / 100.0)
                val scene = classifySpendScene(tx).label
                tx.bankName.lowercase(Locale.US).contains(qLower) ||
                    tx.merchant.orEmpty().lowercase(Locale.US).contains(qLower) ||
                    tx.summary.lowercase(Locale.US).contains(qLower) ||
                    tx.cardLast4.orEmpty().contains(trimmed) ||
                    tx.txMonth.contains(trimmed) ||
                    scene.contains(trimmed) ||
                    amtStr.contains(trimmed)
            }
        }.sortedByDescending { it.txTime }

        val matchedBills = allBills.filter { bill ->
            if (bill.isDismissed) return@filter false
            if (thresholdCents != null) {
                approximateCnyCents(bill.amountCents, bill.currency) >= thresholdCents
            } else {
                val amtStr = String.format(Locale.US, "%.2f", bill.amountCents / 100.0)
                bill.institution.lowercase(Locale.US).contains(qLower) ||
                    bill.itemTitle.orEmpty().lowercase(Locale.US).contains(qLower) ||
                    bill.rawSnippet.lowercase(Locale.US).contains(qLower) ||
                    bill.category.label.contains(trimmed) ||
                    bill.cardLast4.orEmpty().contains(trimmed) ||
                    bill.billMonth.contains(trimmed) ||
                    amtStr.contains(trimmed)
            }
        }.sortedByDescending { it.smsDate }

        return FinanceSearchResult(
            query = trimmed,
            matchedTxs = matchedTxs,
            matchedTxTotalCents = matchedTxs.filter { it.currency == "CNY" }.sumOf { it.amountCents },
            matchedBills = matchedBills,
            matchedBillTotalCnyCents = matchedBills.sumOf { approximateCnyCents(it.amountCents, it.currency) }
        )
    }

    private fun containsAny(text: String, vararg keys: String): Boolean =
        keys.any { text.contains(it) }
}
