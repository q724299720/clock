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
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Subscriptions
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import com.smartclock.domain.model.formatMoney
import com.smartclock.domain.model.formatYuan
import com.smartclock.util.CreditCardCycleAdvice
import com.smartclock.util.CreditCardProfile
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
    val emailTestState by vm.emailTestState.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val searchResult by vm.searchResult.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var activeTab by rememberSaveable { mutableStateOf(FinanceTab.BILLS) }
    var showMenu by rememberSaveable { mutableStateOf(false) }
    var showSettingsSheet by rememberSaveable { mutableStateOf(false) }
    var historyExpanded by rememberSaveable { mutableStateOf(false) }
    var dismissedExpanded by rememberSaveable { mutableStateOf(false) }
    var expandedBank by rememberSaveable { mutableStateOf<String?>(null) }
    var detailBillId by rememberSaveable { mutableStateOf<Long?>(null) }
    var feeTargetBank by rememberSaveable { mutableStateOf<String?>(null) }
    var showCardCycleSheet by rememberSaveable { mutableStateOf(false) }
    var editingCardProfile by remember { mutableStateOf<CreditCardProfile?>(null) }
    var showAddCardDialog by rememberSaveable { mutableStateOf(false) }
    var showSearchSheet by rememberSaveable { mutableStateOf(false) }
    var showBudgetDialog by rememberSaveable { mutableStateOf(false) }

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
            vm.scanAll(monthsBack = 12)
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
        vm.events.collectLatest { event ->
            when (event) {
                is FinanceUiEvent.Toast -> snackbarHostState.showSnackbar(event.message)
                is FinanceUiEvent.BillDismissed -> {
                    val result = snackbarHostState.showSnackbar(
                        message = "已删除「${event.bill.displayTitle}」且不再提醒",
                        actionLabel = "撤销"
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        vm.restoreDismissedBill(event.bill)
                    }
                }
            }
        }
    }

    LaunchedEffect(hasSmsPermission, state.scanMeta.lastScanAt) {
        if (hasSmsPermission && state.scanMeta.lastScanAt == 0L && !state.isScanning) {
            vm.scanAll(monthsBack = 12)
        }
    }

    val canShowContent = hasSmsPermission || state.emailAccounts.isNotEmpty()
    val remindTimeText = String.format(
        Locale.US,
        "%02d:%02d",
        state.scanMeta.remindHour,
        state.scanMeta.remindMinute
    )
    val selectedDetailRow = remember(detailBillId, state.actionableBills, state.historyBills, state.dismissedBills) {
        val id = detailBillId ?: return@remember null
        (state.actionableBills + state.historyBills + state.dismissedBills).firstOrNull { it.bill.id == id }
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
                    if (canShowContent) {
                        IconButton(onClick = { showSearchSheet = true }) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = "搜索账单与消费流水"
                            )
                        }
                    }
                    IconButton(onClick = { showSettingsSheet = true }) {
                        Icon(
                            imageVector = Icons.Default.Email,
                            contentDescription = "邮箱与每日同步设置",
                            tint = if (state.emailAccounts.isNotEmpty()) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                    if (canShowContent) {
                        IconButton(
                            onClick = { vm.scanAll(monthsBack = 12) },
                            enabled = !state.isScanning
                        ) {
                            if (state.isScanning) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(Icons.Default.Refresh, contentDescription = "立即整理短信与邮件")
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
                                    text = { Text("扫描最近 12 个月（短信+邮件）") },
                                    onClick = {
                                        showMenu = false
                                        vm.scanAll(monthsBack = 12, fullEmailRescan = false)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("全量重新扫描（含全部历史）") },
                                    onClick = {
                                        showMenu = false
                                        vm.scanAll(monthsBack = 0, fullEmailRescan = true)
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("今日刷卡排行与账单日校准") },
                                    onClick = {
                                        showMenu = false
                                        showCardCycleSheet = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("邮箱收取与每日定时设置") },
                                    onClick = {
                                        showMenu = false
                                        showSettingsSheet = true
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
        if (!canShowContent) {
            SmsPermissionGate(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                onRequestPermission = {
                    permissionLauncher.launch(Manifest.permission.READ_SMS)
                },
                onConfigureEmail = { showSettingsSheet = true },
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
                    emailCount = state.emailAccounts.size,
                    isScanning = state.isScanning,
                    onOpenSettings = { showSettingsSheet = true },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                )

                if (state.cardCycleAdvices.isNotEmpty()) {
                    BestSwipeCardHero(
                        advices = state.cardCycleAdvices,
                        onClickOpenSheet = { showCardCycleSheet = true },
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                    )
                }

                when (activeTab) {
                    FinanceTab.BILLS -> BillsTabContent(
                        state = state,
                        remindTimeText = remindTimeText,
                        historyExpanded = historyExpanded,
                        dismissedExpanded = dismissedExpanded,
                        onToggleHistory = { historyExpanded = !historyExpanded },
                        onToggleDismissed = { dismissedExpanded = !dismissedExpanded },
                        onSelectCategory = vm::selectCategory,
                        onOpenDetail = { bill -> detailBillId = bill.id },
                        onCreateAllReminders = vm::createRemindersForAllActionable,
                        onCreateSingleReminder = vm::createReminderForBill,
                        onOpenAlarm = onOpenAlarm,
                        onSetPaid = vm::setBillPaid,
                        onDismissBill = vm::dismissBill,
                        onRestoreDismissed = vm::restoreDismissedBill,
                        onBlockInstitution = vm::blockInstitution
                    )

                    FinanceTab.ANALYTICS -> AnalyticsTabContent(
                        state = state,
                        expandedBank = expandedBank,
                        onToggleBank = { bank ->
                            expandedBank = if (expandedBank == bank) null else bank
                        },
                        onEditFeeTarget = { bank -> feeTargetBank = bank },
                        onCalibrateCard = { profile -> editingCardProfile = profile },
                        onSelectScope = { scope ->
                            expandedBank = null
                            vm.selectAnalyticsScope(scope)
                        },
                        onToggleIncludeTransfers = vm::setIncludeDebitTransfers,
                        onStepMonth = { delta ->
                            expandedBank = null
                            vm.stepMonth(delta)
                        },
                        onSelectMonth = { month ->
                            expandedBank = null
                            vm.selectMonth(month)
                        },
                        onOpenSubDetail = { bill -> detailBillId = bill.id },
                        onOpenSearch = { preset ->
                            if (preset != null) vm.setSearchQuery(preset)
                            showSearchSheet = true
                        },
                        onEditBudget = { showBudgetDialog = true }
                    )
                }
            }
        }
    }

    if (selectedDetailRow != null) {
        BillDetailSheet(
            row = selectedDetailRow,
            remindTimeText = remindTimeText,
            onDismiss = { detailBillId = null },
            onCreateReminder = vm::createReminderForBill,
            onOpenAlarm = onOpenAlarm,
            onSetPaid = vm::setBillPaid,
            onDismissBill = vm::dismissBill
        )
    }

    if (feeTargetBank != null) {
        val bank = feeTargetBank!!
        val currentTarget = state.bankFeeProgressMap[bank]?.targetSwipes ?: 0
        FeeTargetPickerDialog(
            bankName = bank,
            currentTarget = currentTarget,
            onDismiss = { feeTargetBank = null },
            onSelect = { target ->
                vm.setBankFeeTarget(bank, target)
                feeTargetBank = null
            }
        )
    }

    if (showCardCycleSheet) {
        CreditCardCycleSheet(
            advices = state.cardCycleAdvices,
            hiddenProfiles = state.hiddenCardProfiles,
            sortMode = state.cardCycleSortMode,
            feeProgressMap = state.bankFeeProgressMap,
            onSelectSortMode = vm::selectCardCycleSortMode,
            onCalibrateCard = { profile -> editingCardProfile = profile },
            onAddCard = { showAddCardDialog = true },
            onRestoreHiddenCard = { bank -> vm.setCreditCardHidden(bank, false) },
            onDismiss = { showCardCycleSheet = false }
        )
    }

    if (editingCardProfile != null || showAddCardDialog) {
        CreditCardProfileEditDialog(
            initial = editingCardProfile,
            onDismiss = {
                editingCardProfile = null
                showAddCardDialog = false
            },
            onSave = { bank, last4, stmtDay, dueDay ->
                vm.saveCreditCardProfile(bank, last4, stmtDay, dueDay)
            },
            onHide = if (editingCardProfile != null) {
                { bank -> vm.setCreditCardHidden(bank, true) }
            } else {
                null
            }
        )
    }

    if (showSearchSheet) {
        FinanceSearchSheet(
            query = searchQuery,
            result = searchResult,
            onQueryChange = vm::setSearchQuery,
            onClickBill = { bill -> detailBillId = bill.id },
            onDismiss = { showSearchSheet = false }
        )
    }

    if (showBudgetDialog) {
        MonthlyBudgetDialog(
            currentBudgetCents = state.scanMeta.monthlyBudgetCents,
            onDismiss = { showBudgetDialog = false },
            onSave = vm::setMonthlyBudgetCents
        )
    }

    if (showSettingsSheet) {
        FinanceSettingsSheet(
            meta = state.scanMeta,
            emailAccounts = state.emailAccounts,
            blockedSources = state.blockedSources,
            emailTestState = emailTestState,
            onDismiss = {
                vm.clearEmailTestState()
                showSettingsSheet = false
            },
            onTestEmail = vm::testEmailConnection,
            onSaveEmail = { email, provider, host, port, authCode ->
                vm.saveEmailAndSync(email, provider, host, port, authCode) {
                    showSettingsSheet = false
                }
            },
            onDeleteEmail = vm::deleteEmailAccount,
            onUpdateSyncSettings = { enabled, dh, dm, autoRem, rh, rm ->
                vm.updateSyncSettings(enabled, dh, dm, autoRem, rh, rm)
            },
            onUnblockSource = vm::unblockInstitution
        )
    }
}

@Composable
private fun FeeTargetPickerDialog(
    bankName: String,
    currentTarget: Int,
    onDismiss: () -> Unit,
    onSelect: (Int) -> Unit
) {
    val options = listOf(0, 5, 6, 8, 12, 15)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("$bankName · 免年费刷卡目标") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "设置本年度免年费所需刷卡笔数，系统将根据已统计的刷卡次数自动追踪进度。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    options.chunked(3).forEach { rowOptions ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            rowOptions.forEach { target ->
                                val selected = target == currentTarget
                                Surface(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onSelect(target) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                                ) {
                                    Box(
                                        modifier = Modifier.padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = if (target == 0) "不追踪" else "${target} 笔/年",
                                            style = MaterialTheme.typography.labelLarge,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun SmsPermissionGate(
    modifier: Modifier = Modifier,
    onRequestPermission: () -> Unit,
    onConfigureEmail: () -> Unit,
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
                    text = "短信 + 邮箱账单与消费分析",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "支持本地短信与 QQ 邮箱账单双源识别，自动提取信用卡、贷款、水电燃气、中英文会员与域名续费，自动核销已付款项并在到期前一天 19:00 提醒。",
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
                            text = "100% 本地离线解析与加密存储，原始短信与邮件内容绝不上传至任何服务器。",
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
                    Text("授权短信并扫描最近 12 个月", fontWeight = FontWeight.SemiBold)
                }
                OutlinedButton(
                    onClick = onConfigureEmail,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Icon(Icons.Default.Email, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("绑定 QQ 邮箱辅助识别")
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
    emailCount: Int,
    isScanning: Boolean,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dailyTime = String.format(Locale.US, "%02d:%02d", meta.dailySyncHour, meta.dailySyncMinute)
    val text = when {
        isScanning -> "正在本地整理短信与邮件，请稍候..."
        meta.lastScanAt == 0L -> "点击右上角刷新开始扫描 · 每日 $dailyTime 自动整理"
        else -> {
            val timeStr = Instant.ofEpochMilli(meta.lastScanAt)
                .atZone(ZoneId.systemDefault())
                .format(scanTimeFormatter)
            val mailPart = if (emailCount > 0) " · 邮箱${emailCount}个" else " · 未绑邮箱(点此绑定)"
            "上次整理 $timeStr（短信${meta.scannedSmsCount}条$mailPart）· 每日$dailyTime"
        }
    }
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenSettings)
    )
}

@Composable
private fun BillsTabContent(
    state: SmsFinanceUiState,
    remindTimeText: String,
    historyExpanded: Boolean,
    dismissedExpanded: Boolean,
    onToggleHistory: () -> Unit,
    onToggleDismissed: () -> Unit,
    onSelectCategory: (BillCategory?) -> Unit,
    onOpenDetail: (SmsBill) -> Unit,
    onCreateAllReminders: () -> Unit,
    onCreateSingleReminder: (SmsBill) -> Unit,
    onOpenAlarm: (Long) -> Unit,
    onSetPaid: (SmsBill, Boolean) -> Unit,
    onDismissBill: (SmsBill) -> Unit,
    onRestoreDismissed: (SmsBill) -> Unit,
    onBlockInstitution: (String) -> Unit
) {
    val pendingWithoutReminder = remember(state.actionableBills) {
        state.actionableBills.count { !it.hasActiveReminder }
    }
    val pendingCnyCents = remember(state.actionableBills) {
        state.actionableBills.filter { it.bill.currency == "CNY" }.sumOf { it.bill.effectiveDueCents }
    }
    val foreignCount = remember(state.actionableBills) {
        state.actionableBills.count { it.bill.currency != "CNY" }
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
                                    text = if (foreignCount > 0) "近期应付款合计（另含 $foreignCount 笔外币）" else "近期应付款合计",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = formatYuan(pendingCnyCents),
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
                        if (pendingWithoutReminder > 0) {
                            Button(
                                onClick = onCreateAllReminders,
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
                                    text = "为其余 $pendingWithoutReminder 条设前一天 $remindTimeText 提醒",
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        } else {
                            Text(
                                text = "✓ 全部近期待付账单已设前一天 $remindTimeText 提醒（点卡片看核销明细）",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            items(state.actionableBills, key = { "act_${it.bill.id}" }) { row ->
                BillCard(
                    row = row,
                    remindTimeText = remindTimeText,
                    onClickCard = { onOpenDetail(row.bill) },
                    onCreateReminder = { onCreateSingleReminder(row.bill) },
                    onOpenAlarm = onOpenAlarm,
                    onSetPaid = { onSetPaid(row.bill, true) },
                    onRestoreUnpaid = null,
                    onDismissBill = { onDismissBill(row.bill) },
                    onRestoreDismissed = null,
                    onBlockInstitution = { onBlockInstitution(row.bill.institution) }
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
                            text = "已自动核销及历史账单均已归入下方折叠列表，点击任意账单可查看完整核销证据链。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        if (state.historyBills.isNotEmpty()) {
            item(key = "history_header") {
                CollapsibleListHeader(
                    title = "已付 / 历史账单（${state.historyBills.size} 条）",
                    expanded = historyExpanded,
                    onToggle = onToggleHistory
                )
            }

            if (historyExpanded) {
                items(state.historyBills, key = { "hist_${it.bill.id}" }) { row ->
                    BillCard(
                        row = row,
                        remindTimeText = remindTimeText,
                        onClickCard = { onOpenDetail(row.bill) },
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
                        },
                        onDismissBill = { onDismissBill(row.bill) },
                        onRestoreDismissed = null,
                        onBlockInstitution = { onBlockInstitution(row.bill.institution) }
                    )
                }
            }
        }

        if (state.dismissedBills.isNotEmpty()) {
            item(key = "dismissed_header") {
                CollapsibleListHeader(
                    title = "已删除 / 忽略不再提醒（${state.dismissedBills.size} 条）",
                    expanded = dismissedExpanded,
                    onToggle = onToggleDismissed
                )
            }

            if (dismissedExpanded) {
                items(state.dismissedBills, key = { "dis_${it.bill.id}" }) { row ->
                    BillCard(
                        row = row,
                        remindTimeText = remindTimeText,
                        onClickCard = { onOpenDetail(row.bill) },
                        onCreateReminder = {},
                        onOpenAlarm = onOpenAlarm,
                        onSetPaid = null,
                        onRestoreUnpaid = null,
                        onDismissBill = null,
                        onRestoreDismissed = { onRestoreDismissed(row.bill) },
                        onBlockInstitution = null
                    )
                }
            }
        }
    }
}

@Composable
private fun CollapsibleListHeader(
    title: String,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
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
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                contentDescription = if (expanded) "收起" else "展开",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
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
    remindTimeText: String,
    onClickCard: () -> Unit,
    onCreateReminder: () -> Unit,
    onOpenAlarm: (Long) -> Unit,
    onSetPaid: (() -> Unit)?,
    onRestoreUnpaid: (() -> Unit)?,
    onDismissBill: (() -> Unit)?,
    onRestoreDismissed: (() -> Unit)?,
    onBlockInstitution: (() -> Unit)?
) {
    val bill = row.bill
    var showCardMenu by remember { mutableStateOf(false) }
    val today = remember { LocalDate.now() }
    val daysUntilDue = remember(bill.dueDate, today) {
        bill.dueDate?.let { ChronoUnit.DAYS.between(today, it) }
    }
    val statusBadge = remember(bill.isPaid, bill.isDismissed, bill.paidReason, daysUntilDue) {
        when {
            bill.isDismissed -> "已删除" to false
            bill.isPaid -> (bill.paidReason ?: "已还清") to false
            daysUntilDue == null -> "请尽快处理" to true
            daysUntilDue < 0 -> "已逾期 ${-daysUntilDue} 天" to true
            daysUntilDue == 0L -> "今天到期" to true
            daysUntilDue == 1L -> "明天到期" to true
            daysUntilDue <= 3L -> "$daysUntilDue 天后到期" to true
            else -> "$daysUntilDue 天后到期" to false
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClickCard),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(9.dp)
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
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = bill.category.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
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
                Spacer(modifier = Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (statusBadge.second) {
                        MaterialTheme.colorScheme.errorContainer
                    } else if (bill.isPaid || bill.isDismissed) {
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
                        } else if (bill.isPaid || bill.isDismissed) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (bill.effectiveDueCents > 0L) {
                            formatMoney(bill.effectiveDueCents, bill.currency)
                        } else {
                            "待续费 / 见详情"
                        },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (bill.isPaid || bill.isDismissed) {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ) {
                        Text(
                            text = "${bill.source.label} · 详情›",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                if (bill.isPartiallyPaid) {
                    Text(
                        text = "部分已还 ${formatMoney(bill.paidCents, bill.currency)} / 原账单 ${formatMoney(bill.amountCents, bill.currency)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }

                val dueText = bill.dueDate?.let { due ->
                    val remindDay = due.minusDays(1)
                    "到期日 $due · 提前1天 ${remindDay.monthValue}/${remindDay.dayOfMonth} $remindTimeText"
                } ?: "无固定到期日（建议尽快处理）"
                Text(
                    text = dueText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (bill.minPayCents != null && bill.minPayCents > 0L && !bill.isPaid) {
                    Text(
                        text = "最低还款 ${formatMoney(bill.minPayCents, bill.currency)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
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
                if (bill.isDismissed && onRestoreDismissed != null) {
                    OutlinedButton(
                        onClick = onRestoreDismissed,
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("恢复此账单")
                    }
                } else if (row.hasActiveReminder && bill.linkedAlarmId != null) {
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

                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (onSetPaid != null) {
                        TextButton(onClick = onSetPaid) {
                            Text("标记已付")
                        }
                    } else if (onRestoreUnpaid != null) {
                        TextButton(onClick = onRestoreUnpaid) {
                            Text("恢复待付")
                        }
                    }
                    if (onDismissBill != null) {
                        IconButton(
                            onClick = onDismissBill,
                            modifier = Modifier.size(38.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.DeleteOutline,
                                contentDescription = "删除此条且不再提醒",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (onBlockInstitution != null) {
                        Box {
                            IconButton(
                                onClick = { showCardMenu = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "更多操作",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showCardMenu,
                                onDismissRequest = { showCardMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("屏蔽「${bill.institution}」所有后续提醒") },
                                    onClick = {
                                        showCardMenu = false
                                        onBlockInstitution()
                                    }
                                )
                            }
                        }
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
    onEditFeeTarget: (String) -> Unit,
    onCalibrateCard: (CreditCardProfile) -> Unit,
    onSelectScope: (AnalyticsScope) -> Unit,
    onToggleIncludeTransfers: (Boolean) -> Unit,
    onStepMonth: (Int) -> Unit,
    onSelectMonth: (String?) -> Unit,
    onOpenSubDetail: (SmsBill) -> Unit,
    onOpenSearch: (String?) -> Unit,
    onEditBudget: () -> Unit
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
    val adviceByBank = remember(state.cardCycleAdvices) {
        state.cardCycleAdvices.associateBy { it.bankName }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 36.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // #7b: Global Search & Aggregation Trigger
        item(key = "analytics_search_bar") {
            FinanceSearchEntryBar(onClick = { onOpenSearch(null) })
        }

        item(key = "analytics_mode") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AnalyticsScope.entries.chunked(2).forEach { rowScopes ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowScopes.forEach { scope ->
                            val selected = state.analyticsScope == scope
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .clickable { onSelectScope(scope) },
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
                                        text = scope.label,
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                        maxLines = 1,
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
                }
                if (state.analyticsScope.supportsDebitTransferToggle) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surface,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onToggleIncludeTransfers(!state.includeDebitTransfers) }
                                .padding(horizontal = 14.dp, vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "包含储蓄卡对外转账",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "跨行转账 / 手机银行转出（已自动剔除还信用卡与还贷）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = state.includeDebitTransfers,
                                onCheckedChange = onToggleIncludeTransfers
                            )
                        }
                    }
                }
                Text(
                    text = when (state.analyticsScope) {
                        AnalyticsScope.CREDIT_SPEND -> "已自动融合短信实时刷卡与电子账单明细（跨源去重，不含储蓄卡）"
                        AnalyticsScope.ALL_SPEND -> "合并统计信用卡与储蓄卡消费，已自动剔除储蓄卡还信用卡/还贷重复扣款"
                        AnalyticsScope.DEBIT_SPEND -> "统计各银行储蓄卡/借记卡日常支付（支付宝、微信、网上支付等），已排除收入、理财与还信用卡"
                        AnalyticsScope.BILL_SUMMARY -> "按各银行每月信用卡账单金额汇总（覆盖所有发送月账单的银行）"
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
                scope = state.analyticsScope,
                totalCents = state.periodTotalCents,
                txCount = state.periodTxCount,
                bankCount = state.bankSummaries.size,
                previousMonthTotalCents = state.previousMonthTotalCents
            )
        }

        // #6: Monthly Budget Pace Card
        if (state.selectedMonth != null || state.scanMeta.monthlyBudgetCents > 0L) {
            item(key = "budget_pace_card") {
                BudgetPaceCard(
                    pace = state.budgetPace,
                    selectedMonth = state.selectedMonth,
                    onEditBudget = onEditBudget
                )
            }
        }

        // #4: Itemized Spend vs Monthly Statement Coverage Diagnosis
        if ((state.analyticsScope == AnalyticsScope.CREDIT_SPEND || state.analyticsScope == AnalyticsScope.ALL_SPEND) &&
            state.coverageDiagnosis.hasGap
        ) {
            item(key = "coverage_diagnosis_card") {
                CoverageDiagnosisCard(
                    diagnosis = state.coverageDiagnosis,
                    onSwitchToBillSummary = { onSelectScope(AnalyticsScope.BILL_SUMMARY) }
                )
            }
        }

        // #1: Future 30-Day Cashflow Forecast + Unbilled Spend Estimate
        if (state.cashflowForecast.buckets.isNotEmpty() || state.cashflowForecast.unbilledCards.isNotEmpty()) {
            item(key = "cashflow_unbilled_card") {
                CashflowAndUnbilledCard(
                    forecast = state.cashflowForecast,
                    onClickBill = onOpenSubDetail
                )
            }
        }

        // #2: All-In Bill Category Breakdown (Flexible vs Fixed)
        if (state.allInBreakdown.rows.isNotEmpty()) {
            item(key = "all_in_breakdown_card") {
                AllInSpendBreakdownCard(breakdown = state.allInBreakdown)
            }
        }

        // #5: Interactive 12-Month Canvas Bar Chart
        if (state.monthlyTotals.isNotEmpty()) {
            item(key = "interactive_bar_chart") {
                InteractiveMonthlyBarChartCard(
                    monthlyTotals = state.monthlyTotals,
                    unit = state.analyticsScope.unit,
                    selectedMonth = state.selectedMonth,
                    monthlyAvgCents = state.annualInsight.monthlyAvgCents,
                    monthlyBudgetCents = state.scanMeta.monthlyBudgetCents,
                    onSelectMonth = { onSelectMonth(it) }
                )
            }
        }

        // 12-Month Annual Spending Overview Card
        if (state.annualInsight.activeMonthCount > 0) {
            item(key = "annual_insight_card") {
                AnnualInsightCard(
                    insight = state.annualInsight,
                    scope = state.analyticsScope
                )
            }
        }

        // #3: Top 5 Large Transactions + Amount Bucket Distribution
        if (state.spendDistribution.topTransactions.isNotEmpty()) {
            item(key = "spend_distribution_card") {
                SpendDistributionCard(distribution = state.spendDistribution)
            }
        }

        // #7a: Offline Scene Classification Breakdown
        if (state.sceneBreakdown.isNotEmpty()) {
            item(key = "spend_scene_card") {
                SpendSceneBreakdownCard(
                    scenes = state.sceneBreakdown,
                    onClickScene = { sceneLabel -> onOpenSearch(sceneLabel) }
                )
            }
        }

        item(key = "bank_breakdown_title") {
            Text(
                text = when (state.analyticsScope) {
                    AnalyticsScope.DEBIT_SPEND -> "各银行储蓄卡消费统计"
                    AnalyticsScope.ALL_SPEND -> "各银行总消费统计（信用卡 + 储蓄卡）"
                    else -> "各银行信用卡统计与免年费进度"
                },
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
                        text = if (state.analyticsScope == AnalyticsScope.DEBIT_SPEND) {
                            "当前时间范围暂无储蓄卡消费记录，可点右上角刷新重新扫描短信，或开启上方「包含储蓄卡对外转账」。"
                        } else {
                            "当前时间范围暂无消费记录，可切换统计维度或绑定邮箱获取完整电子账单明细。"
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(20.dp)
                    )
                }
            }
        } else {
            items(state.bankSummaries, key = { "bank_${state.analyticsScope.name}_${it.bankName}" }) { bank ->
                val showCreditExtras = state.analyticsScope != AnalyticsScope.DEBIT_SPEND &&
                    (state.analyticsScope != AnalyticsScope.ALL_SPEND ||
                        adviceByBank[bank.bankName] != null ||
                        state.bankFeeProgressMap[bank.bankName] != null)
                val cycleAdvice = if (showCreditExtras) adviceByBank[bank.bankName] else null
                BankSpendCard(
                    summary = bank,
                    scope = state.analyticsScope,
                    showCreditCardMeta = showCreditExtras,
                    feeProgress = if (showCreditExtras) state.bankFeeProgressMap[bank.bankName] else null,
                    cycleAdvice = cycleAdvice,
                    totalPeriodCents = state.periodTotalCents.coerceAtLeast(1L),
                    maxBankCents = maxBankCents,
                    expanded = expandedBank == bank.bankName,
                    transactions = txsByBank[bank.bankName].orEmpty(),
                    onClick = { onToggleBank(bank.bankName) },
                    onEditFeeTarget = { onEditFeeTarget(bank.bankName) },
                    onCalibrateCycle = cycleAdvice?.let { advice -> { onCalibrateCard(advice.profile) } }
                )
            }
        }

        // #6: Fixed Subscriptions & Domains Annual Cost Overview
        if (state.subscriptionOverview.items.isNotEmpty()) {
            item(key = "subscription_overview_card") {
                SubscriptionOverviewCard(
                    overview = state.subscriptionOverview,
                    onClickItem = onOpenSubDetail
                )
            }
        }

        if (state.monthlyTotals.isNotEmpty()) {
            item(key = "monthly_trend_card") {
                MonthlyTrendCard(
                    monthlyTotals = state.monthlyTotals,
                    scope = state.analyticsScope,
                    selectedMonth = state.selectedMonth,
                    maxMonthCents = maxMonthCents,
                    onSelectMonth = { onSelectMonth(it) }
                )
            }
        }
    }
}

@Composable
private fun AnnualInsightCard(
    insight: AnnualSpendInsight,
    scope: AnalyticsScope
) {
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
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Insights,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "近 ${insight.activeMonthCount} 个月年度消费总结",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                InsightMetricTile(
                    label = "累计总额",
                    value = formatYuan(insight.total12mCents),
                    modifier = Modifier.weight(1f)
                )
                InsightMetricTile(
                    label = "月均消费",
                    value = formatYuan(insight.monthlyAvgCents),
                    modifier = Modifier.weight(1f)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                InsightMetricTile(
                    label = if (insight.peakMonth != null) "峰值月份 (${formatMonthShort(insight.peakMonth)})" else "峰值月份",
                    value = formatYuan(insight.peakMonthCents),
                    modifier = Modifier.weight(1f)
                )
                InsightMetricTile(
                    label = if (scope == AnalyticsScope.BILL_SUMMARY) "单期均额 (${insight.totalTxCount12m}期)" else "单笔均价 (${insight.totalTxCount12m}笔)",
                    value = formatYuan(insight.avgPerTxCents),
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun InsightMetricTile(
    label: String,
    value: String,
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
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SubscriptionOverviewCard(
    overview: SubscriptionCostOverview,
    onClickItem: (SmsBill) -> Unit
) {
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
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Subscriptions,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "固定订阅与域名开销",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = "共 ${overview.items.size} 项",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (overview.approxAnnualTotalCnyCents > 0L) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    InsightMetricTile(
                        label = "折合年度固定支出",
                        value = "≈ ${formatYuan(overview.approxAnnualTotalCnyCents)}",
                        modifier = Modifier.weight(1f)
                    )
                    InsightMetricTile(
                        label = "折合月均固定支出",
                        value = "≈ ${formatYuan(overview.approxMonthlyTotalCnyCents)}",
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            val today = remember { LocalDate.now() }
            overview.items.forEach { item ->
                val bill = item.bill
                val isPastDue = !bill.isPaid && bill.dueDate != null && bill.dueDate.isBefore(today)
                val statusOrPriceText = when {
                    bill.amountCents > 0L -> formatMoney(bill.amountCents, bill.currency)
                    bill.isPaid -> "已续费"
                    isPastDue -> "已过期"
                    else -> "待续费"
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable { onClickItem(bill) }
                        .padding(vertical = 4.dp),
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
                            text = "${bill.category.label} · ${bill.dueDate?.let { "到期 $it" } ?: "见详情"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = statusOrPriceText,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (isPastDue && bill.amountCents <= 0L) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        if (bill.currency != "CNY" && bill.amountCents > 0L) {
                            Text(
                                text = "≈ ${formatYuan(item.approxAnnualCnyCents)}/年",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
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
    scope: AnalyticsScope,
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
                    text = "${formatMonthLabel(selectedMonth)} · ${scope.label}",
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
                    text = if (scope == AnalyticsScope.BILL_SUMMARY) "账单 $txCount 期" else "付款 $txCount 笔",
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
    scope: AnalyticsScope,
    showCreditCardMeta: Boolean,
    feeProgress: BankFeeProgressUi?,
    cycleAdvice: CreditCardCycleAdvice?,
    totalPeriodCents: Long,
    maxBankCents: Long,
    expanded: Boolean,
    transactions: List<SmsTransaction>,
    onClick: () -> Unit,
    onEditFeeTarget: () -> Unit,
    onCalibrateCycle: (() -> Unit)?
) {
    val unit = scope.unit
    val sharePct = remember(summary.totalCents, totalPeriodCents) {
        (summary.totalCents * 100.0 / totalPeriodCents).coerceIn(0.0, 100.0)
    }
    val barFraction = remember(summary.totalCents, maxBankCents) {
        (summary.totalCents.toFloat() / maxBankCents.toFloat()).coerceIn(0.04f, 1f)
    }
    val isPureDebitCard = scope == AnalyticsScope.DEBIT_SPEND ||
        (transactions.isNotEmpty() && transactions.all { it.txType.isDebit })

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
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f)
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = summary.bankName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                            if (isPureDebitCard) {
                                Surface(
                                    shape = RoundedCornerShape(6.dp),
                                    color = Color(0xFF0E8A5F).copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = "储蓄卡",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color(0xFF0E8A5F),
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 1.dp)
                                    )
                                }
                            }
                        }
                        val avgCents = if (summary.txCount > 0) summary.totalCents / summary.txCount else 0L
                        Text(
                            text = String.format(
                                Locale.US,
                                "%d %s · 占比 %.1f%% · 均 %s",
                                summary.txCount,
                                unit,
                                sharePct,
                                formatYuan(avgCents)
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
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

            // #4: Annual-Fee Waiver Swipe Progress Row (credit card banks only)
            if (showCreditCardMeta) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onEditFeeTarget)
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val target = feeProgress?.targetSwipes ?: 0
                    val swipes = feeProgress?.swipesThisYear ?: 0
                    val year = feeProgress?.year ?: LocalDate.now().year
                    val feeLabel = when {
                        target <= 0 -> "${year}年已刷 $swipes 笔 · 设免年费目标"
                        swipes >= target -> "${year}年已刷 $swipes/$target 笔 · 已免年费 ✓"
                        else -> "${year}年已刷 $swipes/$target 笔 · 还差 ${target - swipes} 笔免年费"
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoAwesome,
                            contentDescription = null,
                            tint = if (target > 0 && swipes >= target) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = feeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (target > 0 && swipes >= target) {
                                MaterialTheme.colorScheme.primary
                            } else if (target > 0) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            fontWeight = if (target > 0) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Text(
                        text = if (target > 0) "修改" else "设置",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            if (cycleAdvice != null && onCalibrateCycle != null) {
                val cycleAccent = if (cycleAdvice.isStatementDayToday) Color(0xFFB4690E) else Color(0xFF0E8A5F)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(onClick = onCalibrateCycle)
                        .padding(vertical = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (cycleAdvice.isStatementDayToday) {
                            "账单日 ${cycleAdvice.profile.statementDay}日 · 今日出账 · 明日刷约${cycleAdvice.estimatedGracePeriodDays}天"
                        } else {
                            "账单日 ${cycleAdvice.profile.statementDay}日 · 刚过${cycleAdvice.daysSinceStatement}天 · 免息约${cycleAdvice.estimatedGracePeriodDays}天"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = cycleAccent,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "校准",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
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
                        val titleText = buildString {
                            append(tx.merchant?.takeIf { it.isNotBlank() } ?: tx.summary)
                            if (!tx.cardLast4.isNullOrBlank()) {
                                append(" · 尾号${tx.cardLast4}")
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = titleText,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val kindTag = when (tx.txType) {
                                    SmsTxType.DEBIT_SPEND -> "储蓄卡"
                                    SmsTxType.DEBIT_TRANSFER -> "储蓄卡转账"
                                    SmsTxType.SPEND -> "信用卡"
                                    SmsTxType.BILL_SUMMARY -> "月账单"
                                }
                                Text(
                                    text = "$timeText · $kindTag · ${tx.source.label}",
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
    scope: AnalyticsScope,
    selectedMonth: String?,
    maxMonthCents: Long,
    onSelectMonth: (String) -> Unit
) {
    val unit = scope.unit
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

private fun formatMonthShort(txMonth: String): String {
    val parts = txMonth.split("-")
    return if (parts.size == 2) "${parts[1].toIntOrNull() ?: parts[1]}月" else txMonth
}
