package com.smartclock.ui.finance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Leaderboard
import androidx.compose.material.icons.filled.PieChart
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartclock.domain.model.MonthlySpendSummary
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.SmsTxType
import com.smartclock.domain.model.formatMoney
import com.smartclock.domain.model.formatYuan
import com.smartclock.util.AllInSpendBreakdown
import com.smartclock.util.AllInSpendGroup
import com.smartclock.util.BudgetHealth
import com.smartclock.util.BudgetPaceStatus
import com.smartclock.util.CashflowForecastInsight
import com.smartclock.util.CoverageDiagnosis
import com.smartclock.util.FinanceSearchResult
import com.smartclock.util.SpendDistributionInsight
import com.smartclock.util.SpendSceneRow
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val shortMdFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd", Locale.US)
private val txShortTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.US)

private val AccentEmerald = Color(0xFF0E8A5F)
private val AccentAmber = Color(0xFFB4690E)
private val AccentPurple = Color(0xFF6B4EFF)
private val AccentTeal = Color(0xFF0F766E)
private val AccentRose = Color(0xFFC2395B)

@Composable
fun FinanceSearchEntryBar(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "搜索账单与流水（如 ETC、农信、燃气、>1000）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

// #6: Monthly Budget Pace Card
@Composable
fun BudgetPaceCard(
    pace: BudgetPaceStatus,
    selectedMonth: String?,
    onEditBudget: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (selectedMonth == null && pace.health == BudgetHealth.UNSET) return

    val accent = when (pace.health) {
        BudgetHealth.UNSET -> MaterialTheme.colorScheme.primary
        BudgetHealth.HEALTHY -> AccentEmerald
        BudgetHealth.FAST_PACE -> AccentAmber
        BudgetHealth.OVER_BUDGET -> MaterialTheme.colorScheme.error
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onEditBudget),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AccountBalanceWallet,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = "月度消费预算",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = if (pace.budgetCents > 0L) "调整预算" else "设月预算",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }

            if (pace.budgetCents <= 0L) {
                Text(
                    text = "设置每月预算上限后，可实时对比「已花进度 vs 本月已过天数」，并在柱状图显示预算水位线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                val fraction = (pace.spentCents.toFloat() / pace.budgetCents.toFloat()).coerceIn(0f, 1f)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = "${formatYuan(pace.spentCents)} / ${formatYuan(pace.budgetCents)}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accent.copy(alpha = 0.14f)
                    ) {
                        val badge = when (pace.health) {
                            BudgetHealth.OVER_BUDGET -> "已超 ${formatYuan(-pace.remainingCents)}"
                            BudgetHealth.FAST_PACE -> "节奏偏快 · 已用 ${pace.usedPct}%"
                            else -> "剩余 ${formatYuan(pace.remainingCents)}"
                        }
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(accent)
                    )
                }
                if (pace.monthElapsedPct != null) {
                    Text(
                        text = "本月已过 ${pace.monthElapsedPct}% · 预算已用 ${pace.usedPct}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

// #4: Itemized Spend vs Monthly Statement Coverage Diagnosis
@Composable
fun CoverageDiagnosisCard(
    diagnosis: CoverageDiagnosis,
    onSwitchToBillSummary: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!diagnosis.hasGap) return
    val bankPreview = diagnosis.billOnlyBanks.take(4).joinToString("、")
    val extra = if (diagnosis.billOnlyBanks.size > 4) "等 ${diagnosis.billOnlyBanks.size} 家银行" else ""

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = AccentAmber.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, AccentAmber.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.CompareArrows,
                        contentDescription = null,
                        tint = AccentAmber,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = "口径对账 · 智能补齐",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = AccentAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = formatYuan(diagnosis.smartMergedTotalCents),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = AccentAmber,
                    maxLines = 1
                )
            }
            Text(
                text = "$bankPreview$extra 本期仅收到月账单、无逐笔短信，逐笔统计可能偏低；智能合并逐笔与月账单后合计约 ${formatYuan(diagnosis.smartMergedTotalCents)}。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "切换「月度账单汇总」核对 ›",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.clickable(onClick = onSwitchToBillSummary)
                )
            }
        }
    }
}

// #1: Future 30-Day Cashflow Forecast + Unbilled Spend Estimate
@Composable
fun CashflowAndUnbilledCard(
    forecast: CashflowForecastInsight,
    onClickBill: (SmsBill) -> Unit,
    modifier: Modifier = Modifier
) {
    if (forecast.buckets.isEmpty() && forecast.unbilledCards.isEmpty()) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CalendarMonth,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "未来 30 天现金流与未出账",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                AnalyticsMetricBox(
                    label = "30天内待付 (${forecast.total30dBillCount}笔)",
                    value = formatYuan(forecast.total30dCnyCents),
                    highlight = forecast.total30dCnyCents > 0L,
                    modifier = Modifier.weight(1f)
                )
                AnalyticsMetricBox(
                    label = "已刷未出账估算",
                    value = formatYuan(forecast.unbilledTotalCents),
                    highlight = false,
                    modifier = Modifier.weight(1f)
                )
            }

            if (forecast.buckets.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "还款节奏分布",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    forecast.buckets.forEach { bucket ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${bucket.label}（${bucket.billCount} 笔）",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = formatYuan(bucket.totalCnyCents),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                            bucket.bills.forEach { bill ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onClickBill(bill) }
                                        .padding(vertical = 2.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "${bill.dueDate?.format(shortMdFmt) ?: "--"} · ${bill.displayTitle}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Text(
                                        text = formatMoney(bill.effectiveDueCents, bill.currency),
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (forecast.unbilledCards.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "本期账单日后已刷（计入下期账单）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    forecast.unbilledCards.forEach { card ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = card.bankName + (card.cardLast4?.let { " · $it" }.orEmpty()),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${card.sinceDate.format(shortMdFmt)}后${card.txCount}笔 · 预计${card.estimatedDueDate.format(shortMdFmt)}还",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = formatYuan(card.unbilledCents),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = AccentEmerald,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

// #2: All-In Bill Breakdown (Flexible Credit Card vs Fixed Loan/Utility/Telecom/Subscription)
@Composable
fun AllInSpendBreakdownCard(
    breakdown: AllInSpendBreakdown,
    modifier: Modifier = Modifier
) {
    if (breakdown.rows.isEmpty()) return

    val groupColors = mapOf(
        AllInSpendGroup.CREDIT_CARD to MaterialTheme.colorScheme.primary,
        AllInSpendGroup.LOAN to AccentRose,
        AllInSpendGroup.UTILITY to AccentEmerald,
        AllInSpendGroup.TELECOM to AccentTeal,
        AllInSpendGroup.SUBSCRIPTION to AccentPurple
    )
    val fixedPct = if (breakdown.totalCnyCents > 0L) {
        (breakdown.fixedCents * 100f / breakdown.totalCnyCents).toInt().coerceIn(0, 100)
    } else {
        0
    }
    val flexPct = (100 - fixedPct).coerceIn(0, 100)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.PieChart,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "全口径账单构成（${breakdown.periodLabel}）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text(
                        text = "含信用卡、贷款利息、水电与订阅",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatYuan(breakdown.totalCnyCents),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "刚性账单 $fixedPct% · 刷卡 $flexPct%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "刚性 ${formatYuan(breakdown.fixedCents)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // Stacked horizontal composition bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                breakdown.rows.forEach { row ->
                    val weight = (row.sharePct / 100f).coerceAtLeast(0.03f)
                    Box(
                        modifier = Modifier
                            .weight(weight)
                            .fillMaxHeight()
                            .background(groupColors[row.group] ?: MaterialTheme.colorScheme.primary)
                    )
                }
            }

            breakdown.rows.forEach { row ->
                val color = groupColors[row.group] ?: MaterialTheme.colorScheme.primary
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(color)
                        )
                        Text(
                            text = "${row.group.label}（${row.count}笔）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = String.format(Locale.US, "%s · %.1f%%", formatYuan(row.totalCnyCents), row.sharePct),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// #5: Interactive 12-Month Canvas Bar Chart with Average & Budget Reference Lines
@Composable
fun InteractiveMonthlyBarChartCard(
    monthlyTotals: List<MonthlySpendSummary>,
    unit: String,
    selectedMonth: String?,
    monthlyAvgCents: Long,
    monthlyBudgetCents: Long,
    onSelectMonth: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (monthlyTotals.isEmpty()) return
    // Chronological left -> right
    val chronological = remember(monthlyTotals) { monthlyTotals.reversed() }
    val maxVal = remember(chronological, monthlyBudgetCents) {
        maxOf(
            chronological.maxOfOrNull { it.totalCents } ?: 1L,
            monthlyBudgetCents,
            1L
        ).toFloat()
    }
    val primaryColor = MaterialTheme.colorScheme.primary
    val mutedBarColor = primaryColor.copy(alpha = 0.30f)
    val avgLineColor = AccentEmerald
    val budgetLineColor = AccentAmber
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.BarChart,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "月度趋势图（点柱切换月份）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            // Legend
            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (monthlyAvgCents > 0L) {
                    LegendDot(color = avgLineColor, label = "月均 ${formatYuan(monthlyAvgCents)}")
                }
                if (monthlyBudgetCents > 0L) {
                    LegendDot(color = budgetLineColor, label = "预算 ${formatYuan(monthlyBudgetCents)}")
                }
            }

            // Canvas chart + clickable month columns
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(152.dp)
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(bottom = 26.dp, top = 8.dp)
                ) {
                    val chartH = size.height
                    val chartW = size.width
                    val count = chronological.size.coerceAtLeast(1)
                    val slotW = chartW / count
                    val barW = (slotW * 0.54f).coerceIn(10f, 44f)

                    // Base axis
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, chartH),
                        end = Offset(chartW, chartH),
                        strokeWidth = 2f
                    )

                    // Bars
                    chronological.forEachIndexed { idx, row ->
                        val ratio = (row.totalCents.toFloat() / maxVal).coerceIn(0.03f, 1f)
                        val barH = chartH * ratio
                        val left = idx * slotW + (slotW - barW) / 2f
                        val isSel = row.txMonth == selectedMonth
                        drawRoundRect(
                            color = if (isSel) primaryColor else mutedBarColor,
                            topLeft = Offset(left, chartH - barH),
                            size = Size(barW, barH),
                            cornerRadius = CornerRadius(8f, 8f)
                        )
                    }

                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f), 0f)
                    if (monthlyAvgCents > 0L) {
                        val yAvg = chartH * (1f - (monthlyAvgCents.toFloat() / maxVal).coerceIn(0f, 1f))
                        drawLine(
                            color = avgLineColor,
                            start = Offset(0f, yAvg),
                            end = Offset(chartW, yAvg),
                            strokeWidth = 3f,
                            pathEffect = dashEffect
                        )
                    }
                    if (monthlyBudgetCents > 0L) {
                        val yBudget = chartH * (1f - (monthlyBudgetCents.toFloat() / maxVal).coerceIn(0f, 1f))
                        drawLine(
                            color = budgetLineColor,
                            start = Offset(0f, yBudget),
                            end = Offset(chartW, yBudget),
                            strokeWidth = 3f,
                            pathEffect = dashEffect
                        )
                    }
                }

                // Transparent full-height clickable tap columns + month labels
                Row(modifier = Modifier.fillMaxSize()) {
                    chronological.forEach { row ->
                        val isSel = row.txMonth == selectedMonth
                        val shortM = row.txMonth.substringAfter('-').toIntOrNull()?.let { "${it}月" } ?: row.txMonth
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .clickable { onSelectMonth(row.txMonth) },
                            verticalArrangement = Arrangement.Bottom,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = shortM,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSel) primaryColor else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }
            }

            // Selected month quick summary line
            val activeRow = chronological.firstOrNull { it.txMonth == selectedMonth } ?: chronological.last()
            Text(
                text = "当前选中 ${activeRow.txMonth}：${formatYuan(activeRow.totalCents)} · ${activeRow.txCount} $unit",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// #3: Top 5 Large Transactions + Amount Bucket Distribution
@Composable
fun SpendDistributionCard(
    distribution: SpendDistributionInsight,
    modifier: Modifier = Modifier
) {
    if (distribution.topTransactions.isEmpty() && distribution.buckets.isEmpty()) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Leaderboard,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "大额消费 Top 5 与金额分段",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            if (distribution.topTransactions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    distribution.topTransactions.forEachIndexed { idx, tx ->
                        val timeText = Instant.ofEpochMilli(tx.txTime)
                            .atZone(ZoneId.systemDefault())
                            .format(txShortTimeFmt)
                        val title = tx.merchant?.takeIf { it.isNotBlank() } ?: tx.summary
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = if (idx == 0) AccentRose.copy(alpha = 0.14f)
                                    else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                ) {
                                    Text(
                                        text = "#${idx + 1}",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (idx == 0) AccentRose else MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "${tx.bankName} · $title",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "$timeText · ${txCardKindLabel(tx.txType)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = formatYuan(tx.amountCents),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }

            if (distribution.buckets.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "单笔金额分段画像",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    distribution.buckets.forEach { bucket ->
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${bucket.label}（${bucket.txCount}笔）",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = String.format(Locale.US, "%s · %.0f%%", formatYuan(bucket.totalCents), bucket.amountSharePct),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth((bucket.amountSharePct / 100f).coerceIn(0.03f, 1f))
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(3.dp))
                                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.72f))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// #7a: Offline Scene Classification Card
@Composable
fun SpendSceneBreakdownCard(
    scenes: List<SpendSceneRow>,
    onClickScene: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (scenes.isEmpty()) return

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Category,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "消费场景自动归类（点场景搜明细）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            scenes.forEach { row ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onClickScene(row.scene.label) }
                        .padding(vertical = 3.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "${row.scene.label}（${row.txCount}笔）",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = String.format(Locale.US, "%s · %.1f%%", formatYuan(row.totalCents), row.sharePct),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((row.sharePct / 100f).coerceIn(0.03f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(3.dp))
                                .background(AccentTeal)
                        )
                    }
                }
            }
        }
    }
}

// #7b: Global Finance Search & Aggregation Sheet
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinanceSearchSheet(
    query: String,
    result: FinanceSearchResult,
    onQueryChange: (String) -> Unit,
    onClickBill: (SmsBill) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val quickChips = listOf(">1000", "支付宝", "ETC", "农信", "燃气", "农业银行", "宁波银行")

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "搜索账单与消费流水",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("输入银行、商户、场景、月份或 >1000") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Default.Close, contentDescription = "清空")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                quickChips.forEach { chip ->
                    val selected = query == chip
                    Surface(
                        modifier = Modifier.clickable { onQueryChange(chip) },
                        shape = RoundedCornerShape(10.dp),
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                    ) {
                        Text(
                            text = chip,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            if (query.isBlank()) {
                Text(
                    text = "支持按银行、商户、尾号、消费场景、月份（如 2026-11）或金额阈值（如 >500）实时聚合统计。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (result.totalMatchCount == 0) {
                Text(
                    text = "未找到包含「$query」的账单或消费记录。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    AnalyticsMetricBox(
                        label = "匹配消费流水 (${result.matchedTxs.size}笔)",
                        value = formatYuan(result.matchedTxTotalCents),
                        highlight = result.matchedTxs.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    )
                    AnalyticsMetricBox(
                        label = "匹配账单 (${result.matchedBills.size}笔)",
                        value = formatYuan(result.matchedBillTotalCnyCents),
                        highlight = result.matchedBills.isNotEmpty(),
                        modifier = Modifier.weight(1f)
                    )
                }

                if (result.matchedBills.isNotEmpty()) {
                    Text(
                        text = "匹配账单（点开看详情）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    result.matchedBills.take(15).forEach { bill ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onDismiss()
                                    onClickBill(bill)
                                },
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = bill.displayTitle,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${bill.category.label} · ${bill.billMonth} · ${if (bill.isPaid) "已付" else "待付"}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = formatMoney(bill.amountCents, bill.currency),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                if (result.matchedTxs.isNotEmpty()) {
                    Text(
                        text = "匹配消费流水（最近 ${result.matchedTxs.size.coerceAtMost(25)} 笔）",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    result.matchedTxs.take(25).forEach { tx ->
                        val timeStr = Instant.ofEpochMilli(tx.txTime)
                            .atZone(ZoneId.systemDefault())
                            .format(txShortTimeFmt)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${tx.bankName} · ${tx.merchant?.takeIf { it.isNotBlank() } ?: tx.summary}",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "$timeStr · ${txCardKindLabel(tx.txType)}${tx.cardLast4?.let { " · 尾号$it" }.orEmpty()}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = formatMoney(tx.amountCents, tx.currency),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }
        }
    }
}

// #6: Monthly Budget Picker Dialog
@Composable
fun MonthlyBudgetDialog(
    currentBudgetCents: Long,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit
) {
    val presets = listOf(0L, 300_000L, 500_000L, 800_000L, 1_000_000L, 1_500_000L)
    var customYuan by remember(currentBudgetCents) {
        mutableStateOf(if (currentBudgetCents > 0L) (currentBudgetCents / 100L).toString() else "")
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("设置月度消费预算") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "用于实时监测当月消费节奏，并在 12 个月柱状图绘制预算参考线。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    presets.chunked(3).forEach { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { preset ->
                                val selected = preset == currentBudgetCents
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable {
                                            onSave(preset)
                                            onDismiss()
                                        },
                                    shape = RoundedCornerShape(10.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 9.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (preset == 0L) "不设预算" else "¥${preset / 100}",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = customYuan,
                    onValueChange = { customYuan = it.filter(Char::isDigit).take(7) },
                    label = { Text("自定义月预算（元）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val yuan = customYuan.toLongOrNull() ?: 0L
                    onSave(yuan * 100L)
                    onDismiss()
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun AnalyticsMetricBox(
    label: String,
    value: String,
    highlight: Boolean,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun txCardKindLabel(txType: SmsTxType): String = when (txType) {
    SmsTxType.SPEND -> "信用卡"
    SmsTxType.DEBIT_SPEND -> "储蓄卡"
    SmsTxType.DEBIT_TRANSFER -> "储蓄卡转账"
    SmsTxType.BILL_SUMMARY -> "月账单"
}

@Composable
private fun LegendDot(color: Color, label: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(color)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
