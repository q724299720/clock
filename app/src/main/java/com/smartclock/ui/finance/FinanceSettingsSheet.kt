package com.smartclock.ui.finance

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.smartclock.data.local.SmsScanMeta
import com.smartclock.domain.model.EmailAccount
import com.smartclock.domain.model.EmailProvider
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FinanceSettingsSheet(
    meta: SmsScanMeta,
    emailAccounts: List<EmailAccount>,
    blockedSources: List<String>,
    emailTestState: EmailTestState,
    onDismiss: () -> Unit,
    onTestEmail: (email: String, host: String, port: Int, authCode: String, provider: EmailProvider) -> Unit,
    onSaveEmail: (email: String, provider: EmailProvider, host: String, port: Int, authCode: String) -> Unit,
    onDeleteEmail: (Long) -> Unit,
    onUpdateSyncSettings: (
        dailySyncEnabled: Boolean,
        dailySyncHour: Int,
        dailySyncMinute: Int,
        autoCreateReminders: Boolean,
        remindHour: Int,
        remindMinute: Int
    ) -> Unit,
    onUnblockSource: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var showAddForm by rememberSaveable(emailAccounts.size) { mutableStateOf(emailAccounts.isEmpty()) }
    var selectedProvider by rememberSaveable { mutableStateOf(EmailProvider.QQ) }
    var emailInput by rememberSaveable { mutableStateOf("") }
    var authCodeInput by rememberSaveable { mutableStateOf("") }
    var hostInput by rememberSaveable { mutableStateOf(EmailProvider.QQ.defaultHost) }
    var portInput by rememberSaveable { mutableStateOf("993") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }

    var dailySyncEnabled by rememberSaveable(meta.dailySyncEnabled) { mutableStateOf(meta.dailySyncEnabled) }
    var dailyHour by rememberSaveable(meta.dailySyncHour) { mutableIntStateOf(meta.dailySyncHour) }
    var dailyMinute by rememberSaveable(meta.dailySyncMinute) { mutableIntStateOf(meta.dailySyncMinute) }
    var autoCreate by rememberSaveable(meta.autoCreateReminders) { mutableStateOf(meta.autoCreateReminders) }
    var remindHour by rememberSaveable(meta.remindHour) { mutableIntStateOf(meta.remindHour) }
    var remindMinute by rememberSaveable(meta.remindMinute) { mutableIntStateOf(meta.remindMinute) }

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
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "邮箱辅助与每日自动整理",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "关闭")
                }
            }

            // Section 1: Daily Sync & Auto Reminder Settings
            Surface(
                modifier = Modifier.fillMaxWidth(),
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
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "每日自动整理与提醒策略",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("每日自动扫描短信和邮件", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "每天 ${fmtHm(dailyHour, dailyMinute)} 自动去重整理并核销已付",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = dailySyncEnabled, onCheckedChange = { dailySyncEnabled = it })
                    }

                    if (dailySyncEnabled) {
                        TimePresetRow(
                            label = "每日整理时间",
                            currentHour = dailyHour,
                            currentMinute = dailyMinute,
                            presets = listOf(8 to 30, 9 to 30, 12 to 0, 20 to 0),
                            onSelect = { h, m ->
                                dailyHour = h
                                dailyMinute = m
                            },
                            onStepMinutes = { delta ->
                                val total = ((dailyHour * 60 + dailyMinute + delta) + 1440) % 1440
                                dailyHour = total / 60
                                dailyMinute = total % 60
                            }
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("新账单全自动建前一天提醒", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                            Text(
                                text = "到期前 1 天 ${fmtHm(remindHour, remindMinute)} 提醒，已付自动关闭",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(checked = autoCreate, onCheckedChange = { autoCreate = it })
                    }

                    TimePresetRow(
                        label = "前一天提醒时间",
                        currentHour = remindHour,
                        currentMinute = remindMinute,
                        presets = listOf(9 to 0, 12 to 0, 19 to 0, 20 to 30),
                        onSelect = { h, m ->
                            remindHour = h
                            remindMinute = m
                        },
                        onStepMinutes = { delta ->
                            val total = ((remindHour * 60 + remindMinute + delta) + 1440) % 1440
                            remindHour = total / 60
                            remindMinute = total % 60
                        }
                    )

                    Button(
                        onClick = {
                            onUpdateSyncSettings(
                                dailySyncEnabled,
                                dailyHour,
                                dailyMinute,
                                autoCreate,
                                remindHour,
                                remindMinute
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text("保存自动整理与提醒时间", fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Section 2: Email Accounts (QQ Mail + IMAP)
            Surface(
                modifier = Modifier.fillMaxWidth(),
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
                                imageVector = Icons.Default.Email,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "邮箱收取（支持中英文账单/续费）",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (!showAddForm) {
                            TextButton(onClick = { showAddForm = true }) {
                                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(2.dp))
                                Text("添加")
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "授权码用本机 Keystore 加密存储，直连 IMAP 只读拉取，不改未读状态、绝不上传服务器。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    emailAccounts.forEach { acc ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.background,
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
                                        text = "${acc.provider.label} · ${acc.email}",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = acc.lastSyncStatus ?: "${acc.imapHost}:${acc.imapPort} · 等待同步",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { onDeleteEmail(acc.id) }) {
                                    Icon(
                                        imageVector = Icons.Default.DeleteOutline,
                                        contentDescription = "删除邮箱",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }

                    if (showAddForm) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            EmailProvider.entries.forEach { provider ->
                                val selected = selectedProvider == provider
                                Surface(
                                    modifier = Modifier.clickable {
                                        selectedProvider = provider
                                        if (provider.defaultHost.isNotBlank()) {
                                            hostInput = provider.defaultHost
                                            portInput = provider.defaultPort.toString()
                                        }
                                    },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.background,
                                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    border = BorderStroke(
                                        1.dp,
                                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                    )
                                ) {
                                    Text(
                                        text = provider.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = selectedProvider.authGuide,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        OutlinedTextField(
                            value = emailInput,
                            onValueChange = { next ->
                                emailInput = next
                                if (next.contains("@")) {
                                    val detected = EmailProvider.detectFromEmail(next)
                                    if (detected != EmailProvider.CUSTOM) {
                                        selectedProvider = detected
                                        hostInput = detected.defaultHost
                                        portInput = detected.defaultPort.toString()
                                    }
                                }
                            },
                            label = { Text("邮箱地址（如 123456@qq.com）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        )

                        OutlinedTextField(
                            value = authCodeInput,
                            onValueChange = { authCodeInput = it },
                            label = { Text("IMAP 授权码 / 应用专用密码") },
                            singleLine = true,
                            visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                        contentDescription = if (passwordVisible) "隐藏" else "显示"
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        )

                        if (selectedProvider == EmailProvider.CUSTOM) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedTextField(
                                    value = hostInput,
                                    onValueChange = { hostInput = it },
                                    label = { Text("IMAP 服务器") },
                                    singleLine = true,
                                    modifier = Modifier.weight(2f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                                OutlinedTextField(
                                    value = portInput,
                                    onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                                    label = { Text("端口") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp)
                                )
                            }
                        }

                        if (!emailTestState.message.isNullOrBlank()) {
                            Text(
                                text = emailTestState.message,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (emailTestState.isSuccess) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    onTestEmail(
                                        emailInput,
                                        hostInput,
                                        portInput.toIntOrNull() ?: 993,
                                        authCodeInput,
                                        selectedProvider
                                    )
                                },
                                enabled = !emailTestState.testing,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                if (emailTestState.testing) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("测试连接")
                                }
                            }
                            Button(
                                onClick = {
                                    onSaveEmail(
                                        emailInput,
                                        selectedProvider,
                                        hostInput,
                                        portInput.toIntOrNull() ?: 993,
                                        authCodeInput
                                    )
                                },
                                enabled = !emailTestState.testing,
                                modifier = Modifier.weight(1.3f),
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text("保存并立即收取", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }

            // Section 3: Blocked Senders
            if (blockedSources.isNotEmpty()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "已屏蔽来源（自动扫描不再提醒）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                        blockedSources.forEach { inst ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(inst, style = MaterialTheme.typography.bodyMedium)
                                TextButton(onClick = { onUnblockSource(inst) }) {
                                    Text("取消屏蔽")
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))
        }
    }
}

@Composable
private fun TimePresetRow(
    label: String,
    currentHour: Int,
    currentMinute: Int,
    presets: List<Pair<Int, Int>>,
    onSelect: (Int, Int) -> Unit,
    onStepMinutes: (Int) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    modifier = Modifier.clickable { onStepMinutes(-30) },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                ) {
                    Text("-30分", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
                Text(
                    text = fmtHm(currentHour, currentMinute),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Surface(
                    modifier = Modifier.clickable { onStepMinutes(30) },
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)
                ) {
                    Text("+30分", style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            presets.forEach { (h, m) ->
                val selected = currentHour == h && currentMinute == m
                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .clickable { onSelect(h, m) },
                    shape = RoundedCornerShape(12.dp),
                    color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f) else MaterialTheme.colorScheme.background,
                    border = BorderStroke(
                        1.dp,
                        if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                    )
                ) {
                    Text(
                        text = fmtHm(h, m),
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp).fillMaxWidth(),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        }
    }
}

private fun fmtHm(hour: Int, minute: Int): String =
    String.format(Locale.US, "%02d:%02d", hour, minute)
