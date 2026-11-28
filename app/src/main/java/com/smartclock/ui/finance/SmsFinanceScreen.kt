package com.smartclock.ui.finance

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartclock.data.local.SmsScanMeta
import com.smartclock.domain.model.BankSpendSummary
import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.MonthlySpendSummary
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.SmsTransaction
import com.smartclock.domain.model.SmsTxType
import com.smartclock.domain.model.formatYuan
import kotlinx.coroutines.flow.collectLatest
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

private val txDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.getDefault())
private val scanTimeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd HH:mm", Locale.getDefault())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SmsFinanceScreen(
    onBack: () -> Unit,
    onOpenAlarm: (Long) -> Unit,
    vm: SmsFinanceViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val state by vm.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by rememberSaveable { mutableStateOf(FinanceTab.BILLS) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var historyExpanded by rememberSaveable { mutableStateOf(false) }
    var expandedBank by rememberSaveable { mutableStateOf<String?>(null) }
    var hasSmsPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasSmsPermission = granted
        if (granted) {
            vm.scanSms(monthsBack = 12)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasSmsPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.READ_SMS
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(vm) {
        vm.messages.collectLatest { msg ->
            snackbarHostState.showSnackbar(msg)
        }
    }

    // Automatically run initial 12-month scan once if permission is already granted and never scanned
    LaunchedEffect(hasSmsPermission, state.scanMeta.lastScanAt) {
        if (hasSmsPermission && state.scanMeta.lastScanAt == 0L && !state.isScanning) {
            vm.scanSms(monthsBack = 12)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "账单与消费",
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (hasSmsPermission) {
                        IconButton(
                            onClick = { vm.scanSms(monthsBack = 12) },
                            enabled = !state.isScanning
                        ) {
                            if (state.isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "扫描最近12个月短信")
                            }
                        }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "更多选项")
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("扫描最近 12 个月短信") },
                                    onClick = {
                                        showMenu = false
                                        vm.scanSms(monthsBack = 12)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("扫描全部历史短信") },
                                    onClick = {
                                        showMenu = false
                                        vm.scanSms(monthsBack = 0)
                                    }
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { padding ->
        if (!hasSmsPermission) {
            SmsPermissionGate(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                onRequestPermission = {
                    permissionLauncher.launch(Manifest.permission.READ_SMS)
                },
                onOpenAppSettings = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                    context.startActivity(intent)
                }
            )
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
            ) {
                FinanceTabSwitcher(
                    activeTab = activeTab,
                    unpaidCount = state.actionableBills.size,
                    onSelectTab = { activeTab = it },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )

                ScanMetaStrip(
                    meta = state.scanMeta,
                    isScanning = state.isScanning,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )

                when (activeTab) {
                    FinanceTab.BILLS -> BillsTabContent(
                        state = state,
                        historyExpanded = historyExpanded,
                        onToggleHistory = { historyExpanded = !historyExpanded },
                        onSelectCategory = vm::selectCategory,
                        onCreateAllReminders = vm::createRemindersForAllActionable,
                        onCreateSingleReminder = vm::createReminderForBill,
                        onOpenAlarm = onOpenAlarm,
                        onSetPaid = vm::setBillPaid
                    )

                    FinanceTab.ANALYTICS -> AnalyticsTabContent(
                        state = state,
                        expandedBank = expandedBank,
                        onToggleBank = { bank ->
                            expandedBank = if (expandedBank == bank) null else bank
                        },
                        onSelectMode = { mode ->
                            expandedBank = null
                            vm.selectAnalyticsMode(mode)
                        },
                        onStepMonth = { delta ->
                            expandedBank = null
                            vm.stepMonth(delta)
                        },
                        onSelectMonth = { month ->
                            expandedBank = null
                            vm.selectMonth(month)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun SmsPermissionGate(
    modifier: Modifier = Modifier,
    onRequestPermission: () -> Unit,
    onOpenAppSettings: () -> Unit
) {
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                    modifier = Modifier.size(52.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
                Text(
                    text = "本地短信账单与消费分析",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "授权读取短信后，将默认扫描最近 12 个月短信，自动提取信用卡、水电燃气、贷款与话费账单，并统计各银行信用卡消费金额和付款次数。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "100% 本地离线解析与存储，原始短信内容绝不上传至任何服务器。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Text("授权并扫描最近 12 个月短信", fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = onOpenAppSettings,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("若系统未弹窗，前往应用权限设置开启")
                }
            }
        }
    }
}

@Composable
private fun FinanceTabSwitcher(
    activeTab: FinanceTab,
    unpaidCount: Int,
    onSelectTab: (FinanceTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        FinanceTab.entries.forEach { tab ->
            val selected = tab == activeTab
            val label = if (tab == FinanceTab.BILLS && unpaidCount > 0) {
                "${tab.label} ($unpaidCount)"
            } else {
                tab.label
            }
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelectTab(tab) },
                shape = RoundedCornerShape(16.dp),
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(
                    1.dp,
                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 11.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

@Composable
private fun ScanMetaStrip(
    meta: SmsScanMeta,
    isScanning: Boolean,
    modifier: Modifier = Modifier
) {
    val text = when {
        isScanning -> "正在本地分析短信，请稍候..."
        meta.lastScanAt == 0L -> "尚未扫描本地短信，点击右上角刷新开始扫描"
        else -> {
            val timeStr = Instant.ofEpochMilli(meta.lastScanAt)
                .atZone(ZoneId.systemDefault())
                .format(scanTimeFormatter)
            val rangeStr = if (meta.scanWindowMonths > 0) "近${meta.scanWindowMonths}月" else "全部历史"
            "上次扫描 $timeStr（$rangeStr · ${meta.scannedSmsCount}条短信）· 仅本地存储"
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.fillMaxWidth()
    )
}

@Composable
private fun BillsTabContent(
    state: SmsFinanceUiState,
    historyExpanded: Boolean,
    onToggleHistory: () -> Unit,
    onSelectCategory: (BillCategory?) -> Unit,
    onCreateAllReminders: () -> Unit,
    onCreateSingleReminder: (SmsBill) -> Unit,
    onOpenAlarm: (Long) -> Unit,
    onSetPaid: (SmsBill, Boolean) -> Unit
) {
    val pendingWithoutReminder = remember(state.actionableBills) {
        state.actionableBills.count { !it.hasActiveReminder }
    }
    val pendingTotalCents = remember(state.actionableBills) {
        state.actionableBills.sumOf { it.bill.amountCents }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "category_filters") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CategoryFilterChip(
                    label = "全部",
                    selected = state.selectedCategory == null,
                    onClick = { onSelectCategory(null) }
                )
                BillCategory.entries.forEach { cat ->
                    CategoryFilterChip(
                        label = cat.label,
                        selected = state.selectedCategory == cat,
                        onClick = { onSelectCategory(cat) }
                    )
                }
            }
        }

        if (state.actionableBills.isNotEmpty()) {
            item(key = "batch_action_hero") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column {
                                Text(
                                    text = "近期应付款合计",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = formatYuan(pendingTotalCents),
                                    style = MaterialTheme.typography.headlineMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Text(
                                text = "共 ${state.actionableBills.size} 笔待付",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            onClick = onCreateAllReminders,
                            enabled = pendingWithoutReminder > 0,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.NotificationsActive,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (pendingWithoutReminder > 0) {
                                    "一键全部设前一天提醒（$pendingWithoutReminder 条）"
                                } else {
                                    "全部待付账单均已设置提醒"
                                },
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
            }

            items(state.actionableBills, key = { "act_${it.bill.id}" }) { row ->
                BillCard(
                    row = row,
                    onCreateReminder = { onCreateSingleReminder(row.bill) },
                    onOpenAlarm = onOpenAlarm,
                    onSetPaid = { onSetPaid(row.bill, true) },
                    onRestoreUnpaid = null
                )
            }
        } else {
            item(key = "empty_actionable") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(36.dp)
                        )
                        Text(
                            text = "暂无近期未付账单",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "已还清或超过 14 天的历史账单会自动归入下方「已付 / 历史账单」。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (state.historyBills.isNotEmpty()) {
            item(key = "history_header") {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onToggleHistory),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "已付 / 历史账单（${state.historyBills.size} 条）",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Icon(
                            imageVector = if (historyExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = if (historyExpanded) "收起" else "展开",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (historyExpanded) {
                items(state.historyBills, key = { "hist_${it.bill.id}" }) { row ->
                    BillCard(
                        row = row,
                        onCreateReminder = { onCreateSingleReminder(row.bill) },
                        onOpenAlarm = onOpenAlarm,
                        onSetPaid = if (!row.bill.isPaid) {
                            { onSetPaid(row.bill, true) }
                        } else {
                            null
                        },
                        onRestoreUnpaid = if (row.bill.isPaid) {
                            { onSetPaid(row.bill, false) }
                        } else {
                            null
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun CategoryFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        )
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun BillCard(
    row: BillRowUi,
    onCreateReminder: () -> Unit,
    onOpenAlarm: (Long) -> Unit,
    onSetPaid: (() -> Unit)?,
    onRestoreUnpaid: (() -> Unit)?
) {
    val bill = row.bill
    val today = remember { LocalDate.now() }
    val daysUntilDue = remember(bill.dueDate, today) {
        bill.dueDate?.let { ChronoUnit.DAYS.between(today, it) }
    }
    val statusBadge = remember(bill.isPaid, daysUntilDue) {
        when {
            bill.isPaid -> "已还清" to false
            daysUntilDue == null -> "请尽快处理" to true
            daysUntilDue < 0 -> "已逾期 ${-daysUntilDue} 天" to true
            daysUntilDue == 0L -> "今天到期" to true
            daysUntilDue == 1L -> "明天到期" to true
            daysUntilDue <= 3L -> "$daysUntilDue 天后到期" to true
            else -> "$daysUntilDue 天后到期" to false
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = bill.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = bill.displayTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (statusBadge.second) {
                        MaterialTheme.colorScheme.errorContainer
                    } else if (bill.isPaid) {
                        MaterialTheme.colorScheme.surfaceVariant
                    } else {
                        MaterialTheme.colorScheme.primary.copy(alpha = 0.1f)
                    }
                ) {
                    Text(
                        text = statusBadge.first,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = if (statusBadge.second) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else if (bill.isPaid) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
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
                        text = if (bill.amountCents > 0L) formatYuan(bill.amountCents) else "待续费 / 见详情",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (bill.isPaid) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    val dueText = bill.dueDate?.let { due ->
                        val remindDay = due.minusDays(1)
                        "到期日 $due · 提前1天 ${remindDay.monthValue}/${remindDay.dayOfMonth} 09:00"
                    } ?: "无固定到期日（建议尽快缴费）"
                    Text(
                        text = dueText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (bill.minPayCents != null && bill.minPayCents > 0L) {
                        Text(
                            text = "最低还款 ${formatYuan(bill.minPayCents)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Text(
                text = bill.rawSnippet,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (row.hasActiveReminder && bill.linkedAlarmId != null) {
                    OutlinedButton(
                        onClick = { onOpenAlarm(bill.linkedAlarmId) },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("已设提醒 · 查看")
                    }
                } else if (!bill.isPaid) {
                    FilledTonalButton(
                        onClick = onCreateReminder,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("设前一天提醒")
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }

                if (onSetPaid != null) {
                    TextButton(onClick = onSetPaid) {
                        Text("标记已付")
                    }
                } else if (onRestoreUnpaid != null) {
                    TextButton(onClick = onRestoreUnpaid) {
                        Text("恢复待付")
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalyticsTabContent(
    state: SmsFinanceUiState,
    expandedBank: String?,
    onToggleBank: (String) -> Unit,
    onSelectMode: (SmsTxType) -> Unit,
    onStepMonth: (Int) -> Unit,
    onSelectMonth: (String?) -> Unit
) {
    val maxBankCents = remember(state.bankSummaries) {
        state.bankSummaries.maxOfOrNull { it.totalCents }?.coerceAtLeast(1L) ?: 1L
    }
    val maxMonthCents = remember(state.monthlyTotals) {
        state.monthlyTotals.maxOfOrNull { it.totalCents }?.coerceAtLeast(1L) ?: 1L
    }
    val txsByBank = remember(state.periodTransactions) {
        state.periodTransactions.groupBy { it.bankName }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "analytics_mode") {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SmsTxType.entries.forEach { mode ->
                        val selected = state.analyticsMode == mode
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onSelectMode(mode) },
                            shape = RoundedCornerShape(14.dp),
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
                                modifier = Modifier.padding(vertical = 9.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (mode == SmsTxType.SPEND) "逐笔消费（含次数）" else "月度账单汇总",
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
                Text(
                    text = if (state.analyticsMode == SmsTxType.SPEND) {
                        "统计发送逐笔消费短信的信用卡银行金额与付款次数"
                    } else {
                        "按各银行每月信用卡账单金额汇总（覆盖未发逐笔短信的银行）"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item(key = "period_selector") {
            PeriodSelectorBar(
                selectedMonth = state.selectedMonth,
                availableMonths = state.availableMonths,
                onStepOlder = { onStepMonth(1) },
                onStepNewer = { onStepMonth(-1) },
                onToggleAll = {
                    if (state.selectedMonth == null) {
                        onSelectMonth(state.availableMonths.firstOrNull())
                    } else {
                        onSelectMonth(null)
                    }
                }
            )
        }

        item(key = "spend_hero") {
            SpendHeroCard(
                selectedMonth = state.selectedMonth,
                mode = state.analyticsMode,
                totalCents = state.periodTotalCents,
                txCount = state.periodTxCount,
                bankCount = state.bankSummaries.size,
                previousMonthTotalCents = state.previousMonthTotalCents
            )
        }

        item(key = "bank_breakdown_title") {
            Text(
                text = "各银行信用卡统计",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
        }

        if (state.bankSummaries.isEmpty()) {
            item(key = "empty_banks") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                ) {
                    Text(
                        text = "当前时间范围暂无信用卡消费记录，可切换统计维度或扫描全部历史短信。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        } else {
            items(state.bankSummaries, key = { "bank_${it.bankName}" }) { bank ->
                BankSpendCard(
                    summary = bank,
                    mode = state.analyticsMode,
                    totalPeriodCents = state.periodTotalCents.coerceAtLeast(1L),
                    maxBankCents = maxBankCents,
                    expanded = expandedBank == bank.bankName,
                    transactions = txsByBank[bank.bankName].orEmpty(),
                    onClick = { onToggleBank(bank.bankName) }
                )
            }
        }

        if (state.monthlyTotals.isNotEmpty()) {
            item(key = "monthly_trend_card") {
                MonthlyTrendCard(
                    monthlyTotals = state.monthlyTotals,
                    mode = state.analyticsMode,
                    selectedMonth = state.selectedMonth,
                    maxMonthCents = maxMonthCents,
                    onSelectMonth = { onSelectMonth(it) }
                )
            }
        }
    }
}

@Composable
private fun PeriodSelectorBar(
    selectedMonth: String?,
    availableMonths: List<String>,
    onStepOlder: () -> Unit,
    onStepNewer: () -> Unit,
    onToggleAll: () -> Unit
) {
    val idx = selectedMonth?.let { availableMonths.indexOf(it) } ?: -1
    val canGoOlder = selectedMonth != null && idx >= 0 && idx + 1 < availableMonths.size
    val canGoNewer = selectedMonth != null && idx > 0

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onStepOlder, enabled = canGoOlder) {
                    Icon(Icons.Default.ChevronLeft, contentDescription = "上一月")
                }
                Text(
                    text = formatMonthLabel(selectedMonth),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                IconButton(onClick = onStepNewer, enabled = canGoNewer) {
                    Icon(Icons.Default.ChevronRight, contentDescription = "下一月")
                }
            }
            TextButton(onClick = onToggleAll, enabled = availableMonths.isNotEmpty()) {
                Text(if (selectedMonth == null) "按月查看" else "全部汇总")
            }
        }
    }
}

@Composable
private fun SpendHeroCard(
    selectedMonth: String?,
    mode: SmsTxType,
    totalCents: Long,
    txCount: Int,
    bankCount: Int,
    previousMonthTotalCents: Long?
) {
    val momText = remember(totalCents, previousMonthTotalCents) {
        val prev = previousMonthTotalCents
        if (prev == null || prev <= 0L) {
            null
        } else {
            val pct = ((totalCents - prev) * 100.0 / prev).toInt()
            if (pct >= 0) "较上月 +$pct%" else "较上月 $pct%"
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.primary,
        contentColor = MaterialTheme.colorScheme.onPrimary
    ) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${formatMonthLabel(selectedMonth)} · ${mode.label}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (momText != null) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.18f)
                    ) {
                        Text(
                            text = momText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimary,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }
            Text(
                text = formatYuan(totalCents),
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp),
                fontWeight = FontWeight.Bold
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (mode == SmsTxType.SPEND) "付款 $txCount 笔" else "账单 $txCount 期",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.92f)
                )
                Text(
                    text = "$bankCount 家银行",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.92f)
                )
            }
        }
    }
}

@Composable
private fun BankSpendCard(
    summary: BankSpendSummary,
    mode: SmsTxType,
    totalPeriodCents: Long,
    maxBankCents: Long,
    expanded: Boolean,
    transactions: List<SmsTransaction>,
    onClick: () -> Unit
) {
    val unit = if (mode == SmsTxType.SPEND) "笔" else "期"
    val sharePct = remember(summary.totalCents, totalPeriodCents) {
        (summary.totalCents * 100.0 / totalPeriodCents).coerceIn(0.0, 100.0)
    }
    val barFraction = remember(summary.totalCents, maxBankCents) {
        (summary.totalCents.toFloat() / maxBankCents.toFloat()).coerceIn(0.04f, 1f)
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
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
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.1f),
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.CreditCard,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = summary.bankName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = String.format(Locale.US, "%d %s · 占比 %.1f%%", summary.txCount, unit, sharePct),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = formatYuan(summary.totalCents),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(7.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(barFraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(4.dp))
                        .background(MaterialTheme.colorScheme.primary)
                )
            }

            AnimatedVisibility(visible = expanded && transactions.isNotEmpty()) {
                Column(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    transactions.take(30).forEach { tx ->
                        val timeText = Instant.ofEpochMilli(tx.txTime)
                            .atZone(ZoneId.systemDefault())
                            .format(txDateFormatter)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = buildString {
                                        append(tx.summary)
                                        if (!tx.cardLast4.isNullOrBlank()) {
                                            append(" · 尾号${tx.cardLast4}")
                                        }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = timeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = formatYuan(tx.amountCents),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (transactions.size > 30) {
                        Text(
                            text = "仅展示最近 30 $unit（共 ${transactions.size} $unit）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthlyTrendCard(
    monthlyTotals: List<MonthlySpendSummary>,
    mode: SmsTxType,
    selectedMonth: String?,
    maxMonthCents: Long,
    onSelectMonth: (String) -> Unit
) {
    val unit = if (mode == SmsTxType.SPEND) "笔" else "期"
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
                    imageVector = Icons.Default.AccountBalance,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "月度消费趋势（点月份切换）",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }

            monthlyTotals.forEach { row ->
                val isSelected = row.txMonth == selectedMonth
                val fraction = (row.totalCents.toFloat() / maxMonthCents.toFloat()).coerceIn(0.05f, 1f)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                            else Color.Transparent
                        )
                        .clickable { onSelectMonth(row.txMonth) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = formatMonthLabel(row.txMonth),
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${formatYuan(row.totalCents)} · ${row.txCount}$unit",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(
                                    if (isSelected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                )
                        )
                    }
                }
            }
        }
    }
}

private fun formatMonthLabel(txMonth: String?): String {
    if (txMonth.isNullOrBlank()) return "全部月份"
    val parts = txMonth.split("-")
    return if (parts.size == 2) "${parts[0]}年${parts[1].toIntOrNull() ?: parts[1]}月" else txMonth
}
