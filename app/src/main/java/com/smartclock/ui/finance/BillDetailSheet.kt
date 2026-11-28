package com.smartclock.ui.finance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Timeline
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.formatMoney
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val trailTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BillDetailSheet(
    row: BillRowUi,
    remindTimeText: String,
    onDismiss: () -> Unit,
    onCreateReminder: (SmsBill) -> Unit,
    onOpenAlarm: (Long) -> Unit,
    onSetPaid: (SmsBill, Boolean) -> Unit,
    onDismissBill: (SmsBill) -> Unit
) {
    val bill = row.bill
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val trailSteps = remember(bill) {
        val persisted = bill.reconcileTrail
            ?.split("\n")
            ?.map { it.trim() }
            ?.filter { it.isNotBlank() }
            .orEmpty()
        if (persisted.isNotEmpty()) {
            persisted
        } else {
            buildList {
                val timeStr = if (bill.smsDate > 0L) {
                    Instant.ofEpochMilli(bill.smsDate)
                        .atZone(ZoneId.systemDefault())
                        .format(trailTimeFormatter)
                } else {
                    bill.billMonth
                }
                val amtPart = if (bill.amountCents > 0L) " ${formatMoney(bill.amountCents, bill.currency)}" else ""
                val duePart = bill.dueDate?.let { "（到期日 $it）" } ?: ""
                add("${if (timeStr.isNotBlank()) "$timeStr " else ""}识别账单$amtPart$duePart · 来源：${bill.source.label}")
                if (bill.paidCents > 0L && !bill.isPaid) {
                    add("累计已还 ${formatMoney(bill.paidCents, bill.currency)}（仍剩 ${formatMoney(bill.remainingCents, bill.currency)}）")
                }
                if (bill.isPaid) {
                    add("已核销：${bill.paidReason?.takeIf { it.isNotBlank() } ?: "已标记已付"}")
                }
            }
        }
    }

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
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = bill.displayTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${bill.category.label} · ${bill.source.label} · 账单月 ${bill.billMonth}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            // Amount & Status Summary Card
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DetailKvRow(
                        label = "当前状态",
                        value = when {
                            bill.isDismissed -> "已删除忽略"
                            bill.isPaid -> "已付（${bill.paidReason ?: "已还清"}）"
                            bill.isPartiallyPaid -> "部分已还"
                            else -> "待付款"
                        },
                        highlight = !bill.isPaid && !bill.isDismissed
                    )
                    DetailKvRow(
                        label = "原账单金额",
                        value = if (bill.amountCents > 0L) formatMoney(bill.amountCents, bill.currency) else "见原文"
                    )
                    if (bill.paidCents > 0L) {
                        DetailKvRow(
                            label = "累计已还",
                            value = formatMoney(bill.paidCents, bill.currency)
                        )
                    }
                    if (!bill.isPaid && bill.effectiveDueCents > 0L) {
                        DetailKvRow(
                            label = "剩余应还",
                            value = formatMoney(bill.effectiveDueCents, bill.currency),
                            highlight = true
                        )
                    }
                    if (bill.minPayCents != null && bill.minPayCents > 0L) {
                        DetailKvRow(
                            label = "最低还款",
                            value = formatMoney(bill.minPayCents, bill.currency)
                        )
                    }
                    DetailKvRow(
                        label = "到期日期",
                        value = bill.dueDate?.let { "$it（前1天 $remindTimeText 提醒）" } ?: "请尽快处理"
                    )
                }
            }

            // Reconciliation Evidence Trail
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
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
                            imageVector = Icons.Default.Timeline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "核销与识别证据链",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (trailSteps.isEmpty()) {
                        Text(
                            text = "来源：${bill.source.label} · 刷新一次即可生成完整时间线轨迹",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        trailSteps.forEachIndexed { idx, step ->
                            val isLast = idx == trailSteps.lastIndex
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 5.dp)
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isLast && bill.isPaid) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outline
                                        )
                                )
                                Text(
                                    text = step,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }
            }

            // Full Raw Snippet (Local-Only)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(18.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "原始本地摘要（仅存本机）",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = bill.rawSnippet,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))

            // Actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (row.hasActiveReminder && bill.linkedAlarmId != null) {
                    OutlinedButton(
                        onClick = {
                            onDismiss()
                            onOpenAlarm(bill.linkedAlarmId)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("查看提醒")
                    }
                } else if (!bill.isPaid && !bill.isDismissed) {
                    Button(
                        onClick = {
                            onCreateReminder(bill)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(Icons.Default.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("设前一天提醒")
                    }
                }

                if (!bill.isDismissed) {
                    OutlinedButton(
                        onClick = {
                            onSetPaid(bill, !bill.isPaid)
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(if (bill.isPaid) "恢复待付" else "标记已付")
                    }
                }
            }

            if (!bill.isDismissed) {
                TextButton(
                    onClick = {
                        onDismissBill(bill)
                        onDismiss()
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("删除此条且后续不再提醒", color = MaterialTheme.colorScheme.error)
                }
            }

            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}

@Composable
private fun DetailKvRow(
    label: String,
    value: String,
    highlight: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = if (highlight) FontWeight.Bold else FontWeight.Medium,
            color = if (highlight) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.End,
            modifier = Modifier
                .weight(1f)
                .padding(start = 12.dp)
        )
    }
}
