package com.smartclock.ui.finance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.smartclock.util.CardCycleSortMode
import com.smartclock.util.CreditCardCycleAdvice
import com.smartclock.util.CreditCardProfile
import java.time.format.DateTimeFormatter
import java.util.Locale

private val cycleDueDateFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd", Locale.US)
private val EmeraldAccent = Color(0xFF0E8A5F)
private val AmberWarning = Color(0xFFB4690E)

@Composable
fun BestSwipeCardHero(
    advices: List<CreditCardCycleAdvice>,
    onClickOpenSheet: () -> Unit,
    modifier: Modifier = Modifier
) {
    val best = advices.firstOrNull() ?: return
    val accent = if (best.isStatementDayToday) AmberWarning else EmeraldAccent

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClickOpenSheet),
        shape = RoundedCornerShape(18.dp),
        color = accent.copy(alpha = 0.08f),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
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
                        imageVector = Icons.Default.CreditCard,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = if (best.isStatementDayToday) "今日账单日 · 建议明日刷" else "今日刷卡首选",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = accent
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = accent.copy(alpha = 0.15f)
                    ) {
                        Text(
                            text = if (best.isStatementDayToday) {
                                "今日出账"
                            } else {
                                "刚过 ${best.daysSinceStatement} 天"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }
                Text(
                    text = "全部 ${advices.size} 张卡 ›",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 1
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = best.displayName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${best.profile.statementDay}日出账 · 预计${best.estimatedDueDate.format(cycleDueDateFmt)}还款",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "免息约 ${best.estimatedGracePeriodDays} 天",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = accent
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreditCardCycleSheet(
    advices: List<CreditCardCycleAdvice>,
    hiddenProfiles: List<CreditCardProfile>,
    sortMode: CardCycleSortMode,
    feeProgressMap: Map<String, BankFeeProgressUi>,
    onSelectSortMode: (CardCycleSortMode) -> Unit,
    onCalibrateCard: (CreditCardProfile) -> Unit,
    onAddCard: () -> Unit,
    onRestoreHiddenCard: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "今日刷卡免息期排行",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "默认严格按「距账单日已过天数最短」排第一，今日账单日已自动避坑",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            // Sort toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CardCycleSortMode.entries.forEach { mode ->
                    val selected = sortMode == mode
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectSortMode(mode) },
                        shape = RoundedCornerShape(12.dp),
                        color = if (selected) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surface
                        },
                        border = BorderStroke(
                            1.dp,
                            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        )
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }

            if (advices.isEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = "暂未识别到信用卡账单日，可点击下方手动添加一张信用卡。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(18.dp)
                    )
                }
            } else {
                advices.forEachIndexed { index, advice ->
                    val isTop = index == 0 && !advice.isStatementDayToday
                    val feeProgress = feeProgressMap[advice.bankName]
                    val cardAccent = when {
                        advice.isStatementDayToday -> AmberWarning
                        isTop -> EmeraldAccent
                        else -> MaterialTheme.colorScheme.primary
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp),
                        color = if (isTop) EmeraldAccent.copy(alpha = 0.06f) else MaterialTheme.colorScheme.surface,
                        border = BorderStroke(
                            width = if (isTop) 1.2.dp else 1.dp,
                            color = if (isTop) EmeraldAccent.copy(alpha = 0.35f)
                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                        )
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
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = cardAccent.copy(alpha = 0.14f)
                                    ) {
                                        Text(
                                            text = when {
                                                advice.isStatementDayToday -> "今日账单日"
                                                isTop -> "#1 首选"
                                                else -> "#${index + 1}"
                                            },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = cardAccent,
                                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                                        )
                                    }
                                    Text(
                                        text = advice.displayName,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = if (advice.isStatementDayToday) {
                                            "今日出账"
                                        } else {
                                            "刚过 ${advice.daysSinceStatement} 天"
                                        },
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = cardAccent
                                    )
                                    Text(
                                        text = if (advice.isStatementDayToday) {
                                            "明日刷约 ${advice.estimatedGracePeriodDays} 天"
                                        } else {
                                            "免息约 ${advice.estimatedGracePeriodDays} 天"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Text(
                                text = buildString {
                                    append("账单日 每月${advice.profile.statementDay}日")
                                    append(" · 预计 ${advice.estimatedDueDate.format(cycleDueDateFmt)} 还款")
                                    append(" · 距下期出账 ${advice.daysUntilNextStatement} 天")
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (advice.isStatementDayToday) {
                                Text(
                                    text = "提示：今天消费若当日入账将计入本期账单，明天再刷即可计入下期享最长免息期。",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AmberWarning
                                )
                            }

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
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                                    ) {
                                        Text(
                                            text = if (advice.profile.isManual) "已校准" else "自动推算",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (feeProgress != null && feeProgress.targetSwipes > 0 && !feeProgress.isWaived) {
                                        Text(
                                            text = "本年还差 ${feeProgress.remainingSwipes} 笔免年费",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.error,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                TextButton(
                                    onClick = { onCalibrateCard(advice.profile) },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Tune,
                                        contentDescription = null,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("校准")
                                }
                            }
                        }
                    }
                }
            }

            if (hiddenProfiles.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
                Text(
                    text = "已隐藏信用卡（${hiddenProfiles.size} 张）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                hiddenProfiles.forEach { hidden ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${hidden.bankName}${hidden.cardLast4?.let { " · $it" }.orEmpty()}（每月${hidden.statementDay}日出账）",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { onRestoreHiddenCard(hidden.bankName) }) {
                            Icon(Icons.Default.Visibility, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("恢复显示")
                        }
                    }
                }
            }

            OutlinedButton(
                onClick = onAddCard,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("手动添加一张信用卡")
            }

            Spacer(modifier = Modifier.height(4.dp))
        }
    }
}

@Composable
fun CreditCardProfileEditDialog(
    initial: CreditCardProfile?,
    onDismiss: () -> Unit,
    onSave: (bankName: String, cardLast4: String?, statementDay: Int, dueDay: Int?) -> Unit,
    onHide: ((String) -> Unit)? = null
) {
    val isEditing = initial != null
    var bankText by remember(initial) { mutableStateOf(initial?.bankName.orEmpty()) }
    var last4Text by remember(initial) { mutableStateOf(initial?.cardLast4.orEmpty()) }
    var statementDayText by remember(initial) { mutableStateOf(initial?.statementDay?.toString().orEmpty()) }
    var dueDayText by remember(initial) { mutableStateOf(initial?.dueDay?.toString().orEmpty()) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(if (isEditing) "校准「${initial!!.bankName}」账单日" else "添加信用卡账单日")
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (!isEditing) {
                    OutlinedTextField(
                        value = bankText,
                        onValueChange = { bankText = it; errorMsg = null },
                        label = { Text("银行名称（如：招商银行）") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                OutlinedTextField(
                    value = statementDayText,
                    onValueChange = { statementDayText = it.filter(Char::isDigit).take(2); errorMsg = null },
                    label = { Text("每月账单日（1–31）*") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = dueDayText,
                    onValueChange = { dueDayText = it.filter(Char::isDigit).take(2); errorMsg = null },
                    label = { Text("每月还款日（1–31，可留空自动推算）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = last4Text,
                    onValueChange = { last4Text = it.filter(Char::isDigit).take(4) },
                    label = { Text("卡号尾号 4 位（选填）") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMsg != null) {
                    Text(
                        text = errorMsg!!,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (isEditing && onHide != null) {
                    TextButton(
                        onClick = {
                            onHide(initial!!.bankName)
                            onDismiss()
                        },
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Text("隐藏此卡（如已销卡，不再参与推荐）", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val bank = bankText.trim()
                    val stmt = statementDayText.toIntOrNull()
                    val due = dueDayText.trim().takeIf { it.isNotBlank() }?.toIntOrNull()
                    when {
                        bank.isBlank() -> errorMsg = "请填写银行名称"
                        stmt == null || stmt !in 1..31 -> errorMsg = "账单日请填写 1 到 31 之间的数字"
                        dueDayText.isNotBlank() && (due == null || due !in 1..31) -> errorMsg = "还款日请填写 1 到 31 之间的数字"
                        else -> {
                            onSave(bank, last4Text.trim().takeIf { it.isNotBlank() }, stmt, due)
                            onDismiss()
                        }
                    }
                }
            ) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消")
            }
        }
    )
}
