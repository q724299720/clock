package com.smartclock.ui.home.reminder

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartclock.domain.model.Alarm
import com.smartclock.domain.model.AlarmType
import com.smartclock.domain.model.AlertPolicy
import com.smartclock.domain.model.CalendarType
import com.smartclock.domain.model.CountdownRuntime
import com.smartclock.domain.model.CountdownStatus
import com.smartclock.domain.model.ScheduleMode
import com.smartclock.domain.model.formatYuan
import com.smartclock.ui.alarm.AlarmUiEvent
import com.smartclock.ui.alarm.AlarmViewModel
import com.smartclock.ui.component.SwipeRevealDeleteContainer
import com.smartclock.ui.theme.TimeDisplayStyle
import com.smartclock.util.AdvanceNotifyHelper
import com.smartclock.util.ReminderScheduleResolver
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext

internal enum class ReminderTimeFilter(val label: String) {
    ALL("全部"),
    TODAY("今天"),
    WEEK("本周"),
    PAST("已过期")
}

internal enum class ReminderTypeFilter(val label: String) {
    ALL("全部"),
    NORMAL("普通"),
    ANNIVERSARY("纪念日"),
    COUNTDOWN("倒计时")
}

@Immutable
internal data class ReminderRowUi(
    val alarm: Alarm,
    val displayTitle: String,
    val displayTime: String,
    val subtitle: String,
    val typeLabel: String,
    val supportsNextActions: Boolean,
    val isPast: Boolean,
    val isQuietReminder: Boolean,
    val hasAdvanceNotify: Boolean,
    val isCountdown: Boolean,
    val isRunningCountdown: Boolean
)

@Immutable
internal data class ReminderSection(
    val key: String,
    val title: String,
    val alarms: List<Alarm>,
    val items: List<ReminderRowUi> = emptyList()
)

private val sectionDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.getDefault())
private val sameYearDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd", Locale.getDefault())
private val monthDayFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("MM-dd", Locale.getDefault())
private val timeFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault())

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ReminderInboxScreen(
    onEdit: (Long) -> Unit,
    onEditNext: (Long) -> Unit,
    onOpenDeleted: () -> Unit,
    onOpenSmsFinance: () -> Unit,
    onAddCountdown: () -> Unit,
    modifier: Modifier = Modifier,
    vm: AlarmViewModel = hiltViewModel()
) {
    val alarms by vm.alarms.collectAsStateWithLifecycle()
    val unpaidBills by vm.unpaidBills.collectAsStateWithLifecycle()
    val bestSwipeCard by vm.bestSwipeCard.collectAsStateWithLifecycle()
    val countdownRuntime by vm.countdownRuntime.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    var timeFilter by rememberSaveable { mutableStateOf(ReminderTimeFilter.ALL) }
    var typeFilter by rememberSaveable { mutableStateOf(ReminderTypeFilter.ALL) }
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var searchQuery by rememberSaveable { mutableStateOf("") }
    var showTypeSheet by rememberSaveable { mutableStateOf(false) }
    var showMoreMenu by rememberSaveable { mutableStateOf(false) }
    var selectionMode by rememberSaveable { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf(emptySet<Long>()) }
    var revealedAlarmId by rememberSaveable { mutableStateOf<Long?>(null) }
    var pastSectionExpanded by rememberSaveable { mutableStateOf(false) }
    var showClearPastDialog by rememberSaveable { mutableStateOf(false) }
    var showQuickSheet by rememberSaveable { mutableStateOf(false) }
    var billBannerDismissed by rememberSaveable { mutableStateOf(false) }
    var bestCardBannerDismissed by rememberSaveable { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val now by produceState(
        initialValue = System.currentTimeMillis(),
        Unit
    ) {
        while (true) {
            val current = System.currentTimeMillis()
            value = current
            delay((60_000L - current % 60_000L).coerceAtLeast(1L))
        }
    }

    LaunchedEffect(vm) {
        vm.events.collectLatest { event ->
            when (event) {
                is AlarmUiEvent.Deleted -> {
                    val message = if (event.count == 1) {
                        "已删除 1 条提醒"
                    } else {
                        "已删除 ${event.count} 条提醒"
                    }
                    val result = snackbarHostState.showSnackbar(
                        message = message,
                        actionLabel = "撤销"
                    )
                    if (result == SnackbarResult.ActionPerformed) {
                        vm.restoreDeletedMany(event.trashIds)
                    }
                }
                is AlarmUiEvent.Message -> {
                    snackbarHostState.showSnackbar(message = event.text)
                }
            }
        }
    }

    val projection by produceState(
        initialValue = ReminderInboxProjection(emptyList(), emptyList()),
        alarms,
        countdownRuntime,
        now,
        timeFilter,
        typeFilter,
        searchQuery
    ) {
        value = withContext(Dispatchers.Default) {
            buildReminderInboxProjection(
                alarms = alarms,
                countdownRuntime = countdownRuntime,
                now = now,
                timeFilter = timeFilter,
                typeFilter = typeFilter,
                searchQuery = searchQuery
            )
        }
    }
    val filteredAlarms = projection.filteredAlarms
    val sections = projection.sections

    val enabledCount = remember(alarms) { alarms.count { it.enabled } }
    val visibleSelectedAlarms = remember(filteredAlarms, selectedIds) {
        filteredAlarms.filter { it.id in selectedIds }
    }
    val allSelected = filteredAlarms.isNotEmpty() && filteredAlarms.all { it.id in selectedIds }

    val currentSelectionMode by rememberUpdatedState(selectionMode)
    val currentOnEdit by rememberUpdatedState(onEdit)
    val currentOnEditNext by rememberUpdatedState(onEditNext)
    val hasRevealedItem = remember { { revealedAlarmId != null } }
    val handleRevealRequest = remember<(Long?) -> Unit> { { id -> revealedAlarmId = id } }
    val handleItemClick = remember<(Long) -> Unit> {
        { alarmId ->
            if (currentSelectionMode) {
                selectedIds = selectedIds.toggle(alarmId)
            } else {
                currentOnEdit(alarmId)
            }
        }
    }
    val handleItemLongPress = remember<(Long) -> Unit> {
        { alarmId ->
            if (currentSelectionMode) {
                selectedIds = selectedIds.toggle(alarmId)
            } else {
                selectionMode = true
                selectedIds = selectedIds + alarmId
            }
        }
    }
    val handleToggle = remember<(Alarm, Boolean) -> Unit>(vm) { { alarm, enabled -> vm.toggle(alarm, enabled) } }
    val handleSkipToday = remember<(Alarm) -> Unit>(vm) { { alarm -> vm.skipToday(alarm) } }
    val handleEditNext = remember<(Long) -> Unit> { { alarmId -> currentOnEditNext(alarmId) } }
    val handleReschedulePast = remember<(Alarm, Long) -> Unit>(vm) { { alarm, days -> vm.reschedulePastOnce(alarm, days) } }
    val handleDelete = remember<(Alarm) -> Unit>(vm) { { alarm -> vm.delete(alarm) } }

    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }
            .collectLatest { isScrolling ->
                if (isScrolling && revealedAlarmId != null) revealedAlarmId = null
            }
    }

    LaunchedEffect(timeFilter, typeFilter, searchQuery, selectionMode) {
        revealedAlarmId = null
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.padding(end = 80.dp)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            ReminderHeader(
                enabledCount = enabledCount,
                searchVisible = searchVisible,
                onOpenSmsFinance = onOpenSmsFinance,
                onOpenQuickCreate = { showQuickSheet = true },
                onToggleSearch = {
                    searchVisible = !searchVisible
                    if (!searchVisible) searchQuery = ""
                },
                onOpenTypeFilter = { showTypeSheet = true },
                showMoreMenu = showMoreMenu,
                onShowMoreMenu = { showMoreMenu = true },
                onDismissMoreMenu = { showMoreMenu = false },
                onOpenDeleted = {
                    showMoreMenu = false
                    onOpenDeleted()
                },
                onToggleSelectionMode = {
                    showMoreMenu = false
                    selectionMode = !selectionMode
                    if (!selectionMode) selectedIds = emptySet()
                }
            )

            if (searchVisible) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    singleLine = true,
                    placeholder = { Text("搜索提醒标题、备注、时间") },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "清空搜索")
                            }
                        }
                    },
                    shape = RoundedCornerShape(18.dp)
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 18.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                ReminderTimeFilter.entries.forEach { item ->
                    TimeFilterPill(
                        text = item.label,
                        selected = item == timeFilter,
                        modifier = Modifier.weight(1f),
                        onClick = { timeFilter = item }
                    )
                }
            }

            val nearDueBills = remember(unpaidBills, now) {
                val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
                unpaidBills.filter { bill ->
                    val due = bill.dueDate
                    if (due != null) {
                        !due.isBefore(today.minusDays(3)) && !due.isAfter(today.plusDays(10))
                    } else {
                        val smsDay = Instant.ofEpochMilli(bill.smsDate).atZone(ZoneId.systemDefault()).toLocalDate()
                        !smsDay.isBefore(today.minusDays(7))
                    }
                }
            }
            if (!billBannerDismissed && !selectionMode && nearDueBills.isNotEmpty() && timeFilter != ReminderTimeFilter.PAST) {
                val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate()
                val within7 = nearDueBills.any { it.dueDate == null || !it.dueDate.isAfter(today.plusDays(7)) }
                val cnySum = nearDueBills.filter { it.currency == "CNY" }.sumOf { it.effectiveDueCents }
                val labelPrefix = if (within7) "近7天" else "近10天"
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clickable(onClick = onOpenSmsFinance),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.22f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = buildString {
                                append("$labelPrefix ${nearDueBills.size} 笔待付")
                                if (cnySum > 0L) append(" · ${formatYuan(cnySum)}")
                                append(" ›")
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { billBannerDismissed = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "收起账单条",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            val topSwipeCard = bestSwipeCard
            if (!bestCardBannerDismissed && !selectionMode && topSwipeCard != null && timeFilter != ReminderTimeFilter.PAST) {
                val cardAccent = if (topSwipeCard.isStatementDayToday) Color(0xFFB4690E) else Color(0xFF0E8A5F)
                val showBillAbove = !billBannerDismissed && nearDueBills.isNotEmpty()
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = if (showBillAbove) 8.dp else 12.dp)
                        .clickable(onClick = onOpenSmsFinance),
                    shape = RoundedCornerShape(16.dp),
                    color = cardAccent.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, cardAccent.copy(alpha = 0.24f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Default.CreditCard,
                            contentDescription = null,
                            tint = cardAccent,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = if (topSwipeCard.isStatementDayToday) {
                                "首选刷卡：${topSwipeCard.bankName} 今日账单日 · 明日刷约${topSwipeCard.estimatedGracePeriodDays}天 ›"
                            } else {
                                "首选刷卡：${topSwipeCard.bankName} · 刚过${topSwipeCard.daysSinceStatement}天 · 免息${topSwipeCard.estimatedGracePeriodDays}天 ›"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = cardAccent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { bestCardBannerDismissed = true },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "收起刷卡推荐",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }

            if (typeFilter == ReminderTypeFilter.COUNTDOWN && !selectionMode) {
                Button(
                    onClick = onAddCountdown,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                ) {
                    Text("新建倒计时")
                }
            }

            if (timeFilter == ReminderTimeFilter.PAST && !selectionMode && filteredAlarms.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 14.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "共 ${filteredAlarms.size} 条已过期提醒",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = { showClearPastDialog = true }) {
                            Icon(
                                imageVector = Icons.Default.DeleteSweep,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("一键清空", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }

            if (selectionMode) {
                SelectionActionBar(
                    count = selectedIds.size,
                    allSelected = allSelected,
                    hasSelection = selectedIds.isNotEmpty(),
                    onToggleSelectAll = {
                        selectedIds = if (allSelected) emptySet() else filteredAlarms.mapTo(linkedSetOf()) { it.id }
                    },
                    onEnable = { vm.toggleMany(visibleSelectedAlarms, true) },
                    onDisable = { vm.toggleMany(visibleSelectedAlarms, false) },
                    onDelete = {
                        vm.deleteMany(visibleSelectedAlarms)
                        selectedIds = emptySet()
                        selectionMode = false
                    }
                )
            }

            if (sections.isEmpty()) {
                EmptyReminderState(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = 32.dp)
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = if (selectionMode) 12.dp else 18.dp),
                    contentPadding = PaddingValues(bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    sections.forEach { section ->
                        val isCollapsiblePast = section.key == "past" &&
                            timeFilter == ReminderTimeFilter.ALL &&
                            searchQuery.isBlank()
                        stickyHeader(
                            key = "${section.key}_header",
                            contentType = if (isCollapsiblePast) "past_section_header" else "section_header"
                        ) {
                            if (isCollapsiblePast) {
                                CollapsiblePastSectionHeader(
                                    count = section.items.size,
                                    expanded = pastSectionExpanded,
                                    onToggle = { pastSectionExpanded = !pastSectionExpanded }
                                )
                            } else {
                                ReminderSectionHeader(section.title)
                            }
                        }
                        if (!isCollapsiblePast || pastSectionExpanded) {
                            items(
                                items = section.items,
                                key = { it.alarm.id },
                                contentType = { if (it.isRunningCountdown) "countdown_card" else "reminder_card" }
                            ) { row ->
                                val alarm = row.alarm
                                ReminderCardCompact(
                                    row = row,
                                    now = now,
                                    countdownRuntime = if (row.isCountdown) {
                                        countdownRuntime?.takeIf { it.alarmId == alarm.id }
                                    } else {
                                        null
                                    },
                                    selectionMode = selectionMode,
                                    selected = if (selectionMode) alarm.id in selectedIds else false,
                                    isRevealed = revealedAlarmId == alarm.id,
                                    hasRevealedItem = hasRevealedItem,
                                    onRevealRequest = handleRevealRequest,
                                    onClick = handleItemClick,
                                    onLongPress = handleItemLongPress,
                                    onToggle = handleToggle,
                                    onSkipToday = handleSkipToday,
                                    onEditNext = handleEditNext,
                                    onReschedulePast = handleReschedulePast,
                                    onDelete = handleDelete
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showClearPastDialog) {
        AlertDialog(
            onDismissRequest = { showClearPastDialog = false },
            title = { Text("清空已过期提醒？") },
            text = { Text("将删除这 ${filteredAlarms.size} 条已过期提醒，删除后仍可在「最近删除」中恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    showClearPastDialog = false
                    vm.deleteMany(filteredAlarms)
                }) {
                    Text("清空", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showClearPastDialog = false }) {
                    Text("取消")
                }
            }
        )
    }

    if (showQuickSheet) {
        QuickReminderSheet(
            onDismiss = { showQuickSheet = false },
            onConfirm = { parsed ->
                showQuickSheet = false
                vm.saveQuick(parsed.alarm, parsed.summary)
            }
        )
    }

    if (showTypeSheet) {
        TypeFilterSheet(
            selected = typeFilter,
            onDismiss = { showTypeSheet = false },
            onSelected = {
                typeFilter = it
                showTypeSheet = false
            }
        )
    }
}

@Composable
private fun ReminderHeader(
    enabledCount: Int,
    searchVisible: Boolean,
    onOpenSmsFinance: () -> Unit,
    onOpenQuickCreate: () -> Unit,
    onToggleSearch: () -> Unit,
    onOpenTypeFilter: () -> Unit,
    showMoreMenu: Boolean,
    onShowMoreMenu: () -> Unit,
    onDismissMoreMenu: () -> Unit,
    onOpenDeleted: () -> Unit,
    onToggleSelectionMode: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "提醒",
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 32.sp, lineHeight = 36.sp),
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f)
            )
            Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                IconButton(
                    onClick = onOpenSmsFinance,
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ReceiptLong,
                        contentDescription = "账单与消费",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onOpenQuickCreate,
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Bolt,
                        contentDescription = "一句话速建",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onToggleSearch,
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(
                        imageVector = if (searchVisible) Icons.Default.Close else Icons.Default.Search,
                        contentDescription = if (searchVisible) "关闭搜索" else "搜索"
                    )
                }
                IconButton(
                    onClick = onOpenTypeFilter,
                    modifier = Modifier.size(42.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = "类型筛选")
                }
                Box {
                    IconButton(
                        onClick = onShowMoreMenu,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Icon(Icons.Default.MoreVert, contentDescription = "更多")
                    }
                    DropdownMenu(
                        expanded = showMoreMenu,
                        onDismissRequest = onDismissMoreMenu
                    ) {
                        DropdownMenuItem(
                            text = { Text("短信账单与消费") },
                            onClick = {
                                onDismissMoreMenu()
                                onOpenSmsFinance()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("批量选择") },
                            onClick = onToggleSelectionMode
                        )
                        DropdownMenuItem(
                            text = { Text("最近删除") },
                            onClick = onOpenDeleted
                        )
                    }
                }
            }
        }
        Text(
            text = "已启用 $enabledCount 条提醒",
            style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
}

@Composable
private fun TimeFilterPill(
    text: String,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
        contentColor = if (selected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(
            1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        shadowElevation = if (selected) 2.dp else 0.dp
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = text,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 15.sp),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
            )
        }
    }
}

@Composable
private fun SelectionActionBar(
    count: Int,
    allSelected: Boolean,
    hasSelection: Boolean,
    onToggleSelectAll: () -> Unit,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 14.dp),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = "已选择 $count 项",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(onClick = onToggleSelectAll) {
                    Text(if (allSelected) "取消全选" else "全选")
                }
                Row {
                    TextButton(onClick = onEnable, enabled = hasSelection) { Text("启用") }
                    TextButton(onClick = onDisable, enabled = hasSelection) { Text("停用") }
                    TextButton(onClick = onDelete, enabled = hasSelection) { Text("删除") }
                }
            }
        }
    }
}

@Composable
private fun CollapsiblePastSectionHeader(
    count: Int,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onToggle),
        color = MaterialTheme.colorScheme.background
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "已过期（$count 条）",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = if (expanded) "收起" else "展开",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "收起已过期" else "展开已过期",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun ReminderSectionHeader(title: String) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(top = 6.dp, bottom = 6.dp)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall.copy(fontSize = 18.sp),
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun EmptyReminderState(modifier: Modifier = Modifier) {
    Box(modifier = modifier, contentAlignment = Alignment.TopCenter) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = "暂无提醒",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = "点击右下角加号创建提醒",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun rememberCountdownDisplayNow(
    alarmId: Long,
    now: Long,
    countdownRuntime: CountdownRuntime?
): Long {
    val liveNow by produceState(
        initialValue = now,
        alarmId,
        countdownRuntime?.status,
        countdownRuntime?.endAt
    ) {
        while (true) {
            value = System.currentTimeMillis()
            delay(1000)
        }
    }
    return liveNow
}

@Composable
private fun ReminderCardCompact(
    row: ReminderRowUi,
    now: Long,
    countdownRuntime: CountdownRuntime?,
    onToggle: (Alarm, Boolean) -> Unit,
    onClick: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onLongPress: (Long) -> Unit = {},
    onSkipToday: (Alarm) -> Unit = {},
    onEditNext: (Long) -> Unit = {},
    onReschedulePast: (Alarm, Long) -> Unit = { _, _ -> },
    onDelete: (Alarm) -> Unit = {},
    isRevealed: Boolean,
    hasRevealedItem: () -> Boolean,
    onRevealRequest: (Long?) -> Unit,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    showActions: Boolean = true
) {
    val alarm = row.alarm
    val displayTime: String
    val displaySubtitle: String
    if (row.isRunningCountdown && countdownRuntime != null) {
        val liveNow = rememberCountdownDisplayNow(alarm.id, now, countdownRuntime)
        val remaining = countdownRuntime.remainingAt(liveNow)
        displayTime = formatDuration(remaining)
        displaySubtitle = "剩余 $displayTime"
    } else {
        displayTime = row.displayTime
        displaySubtitle = row.subtitle
    }
    var showActionsMenu by remember(alarm.id) { mutableStateOf(false) }
    val dividerHeight = 40.dp
    val timeAreaWidth = if (row.isCountdown) 96.dp else 78.dp
    val timeFontSize = if (row.isCountdown) 20.sp else 27.sp
    val timeLineHeight = if (row.isCountdown) 22.sp else 29.sp
    val canRevealDelete = !selectionMode
    SwipeRevealDeleteContainer(
        itemId = alarm.id,
        isRevealed = isRevealed,
        hasRevealedItem = hasRevealedItem,
        enabled = canRevealDelete,
        onRevealRequest = onRevealRequest,
        onForegroundClick = { onClick(alarm.id) },
        onForegroundLongClick = { onLongPress(alarm.id) },
        onDelete = { onDelete(alarm) },
        modifier = modifier
    ) { foregroundModifier ->
        Surface(
            modifier = foregroundModifier,
            color = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(22.dp),
            border = BorderStroke(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.82f)
            ),
            shadowElevation = 2.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (selectionMode) {
                    Surface(
                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .padding(8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                }

                Box(
                    modifier = Modifier
                        .width(timeAreaWidth)
                        .height(dividerHeight),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Text(
                        text = displayTime,
                        style = TimeDisplayStyle.copy(
                            fontSize = timeFontSize,
                            lineHeight = timeLineHeight
                        ),
                        color = if (alarm.enabled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.Start
                    )
                }

                Box(
                    modifier = Modifier
                        .padding(horizontal = 8.dp)
                        .width(1.dp)
                        .height(dividerHeight)
                        .background(
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.72f),
                            RoundedCornerShape(999.dp)
                        )
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .widthIn(min = 0.dp),
                    verticalArrangement = Arrangement.Center
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = row.displayTitle,
                            style = MaterialTheme.typography.titleMedium.copy(
                                fontSize = 15.5.sp,
                                lineHeight = 20.sp
                            ),
                            fontWeight = FontWeight.SemiBold,
                            color = if (alarm.enabled) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (row.isQuietReminder && !row.isPast) {
                            Icon(
                                imageVector = Icons.Default.NotificationsNone,
                                contentDescription = "轻提醒",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f),
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        if (row.hasAdvanceNotify && !row.isPast) {
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    text = "提前",
                                    style = MaterialTheme.typography.labelSmall.copy(
                                        fontSize = 9.sp,
                                        lineHeight = 10.sp
                                    ),
                                    maxLines = 1,
                                    softWrap = false,
                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.primary.copy(
                                alpha = if (alarm.enabled) 0.09f else 0.05f
                            ),
                            contentColor = if (alarm.enabled) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.primary.copy(
                                    alpha = if (alarm.enabled) 0.14f else 0.08f
                                )
                            )
                        ) {
                            Text(
                                text = row.typeLabel,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontSize = 10.sp,
                                    lineHeight = 12.sp,
                                    letterSpacing = 0.sp
                                ),
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }

                        Text(
                            text = displaySubtitle,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontSize = 11.5.sp,
                                lineHeight = 14.sp
                            ),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (!selectionMode) {
                    if (showActions) {
                        Box(
                            modifier = Modifier.padding(start = 2.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clickable { showActionsMenu = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MoreVert,
                                    contentDescription = "更多",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            if (showActionsMenu) {
                                DropdownMenu(
                                    expanded = true,
                                    onDismissRequest = { showActionsMenu = false }
                                ) {
                                    if (row.supportsNextActions) {
                                        DropdownMenuItem(
                                            text = { Text("跳过今天") },
                                            onClick = {
                                                showActionsMenu = false
                                                onSkipToday(alarm)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("仅本次修改") },
                                            onClick = {
                                                showActionsMenu = false
                                                onEditNext(alarm.id)
                                            }
                                        )
                                    }
                                    if (row.isPast && alarm.type == AlarmType.ONCE) {
                                        DropdownMenuItem(
                                            text = { Text("明天此时再提醒") },
                                            onClick = {
                                                showActionsMenu = false
                                                onReschedulePast(alarm, 1L)
                                            }
                                        )
                                        DropdownMenuItem(
                                            text = { Text("下周此时再提醒") },
                                            onClick = {
                                                showActionsMenu = false
                                                onReschedulePast(alarm, 7L)
                                            }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("删除") },
                                        onClick = {
                                            showActionsMenu = false
                                            onDelete(alarm)
                                        }
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.width(46.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Switch(
                            checked = alarm.enabled,
                            onCheckedChange = { enabled -> onToggle(alarm, enabled) },
                            modifier = Modifier.graphicsLayer {
                                scaleX = 0.80f
                                scaleY = 0.80f
                            },
                            colors = SwitchDefaults.colors(
                                checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
                                checkedTrackColor = MaterialTheme.colorScheme.primary,
                                uncheckedThumbColor = MaterialTheme.colorScheme.surface,
                                uncheckedTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                                uncheckedBorderColor = MaterialTheme.colorScheme.outlineVariant
                            )
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TypeFilterSheet(
    selected: ReminderTypeFilter,
    onDismiss: () -> Unit,
    onSelected: (ReminderTypeFilter) -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(modifier = Modifier.padding(bottom = 24.dp)) {
            Text(
                text = "筛选类型",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
            )
            ReminderTypeFilter.entries.forEachIndexed { index, item ->
                ListItem(
                    headlineContent = { Text(item.label) },
                    supportingContent = {
                        if (item == selected) {
                            Text("当前筛选")
                        }
                    },
                    trailingContent = {
                        if (item == selected) {
                            Icon(Icons.Default.CheckCircle, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    },
                    modifier = Modifier.clickable(onClick = { onSelected(item) })
                )
                if (index != ReminderTypeFilter.entries.lastIndex) {
                    HorizontalDivider()
                }
            }
        }
    }
}

@Immutable
internal data class ReminderInboxProjection(
    val filteredAlarms: List<Alarm>,
    val sections: List<ReminderSection>
)

private data class ComputedReminder(
    val alarm: Alarm,
    val runtime: CountdownRuntime?,
    val referenceTime: Long?,
    val row: ReminderRowUi
)

internal fun buildReminderInboxProjection(
    alarms: List<Alarm>,
    countdownRuntime: CountdownRuntime?,
    now: Long,
    timeFilter: ReminderTimeFilter,
    typeFilter: ReminderTypeFilter,
    searchQuery: String
): ReminderInboxProjection {
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val weekEnd = today.plusDays(6)
    val normalizedQuery = searchQuery.trim()

    val computed = alarms
        .filterBy(typeFilter)
        .mapNotNull { alarm ->
            val runtime = countdownRuntime?.takeIf { it.alarmId == alarm.id }
            val referenceTime = reminderReferenceTime(alarm, runtime, now)
            val matchesTime = when (timeFilter) {
                ReminderTimeFilter.ALL -> true
                ReminderTimeFilter.TODAY -> referenceTime?.toLocalDate(zone) == today
                ReminderTimeFilter.WEEK -> referenceTime?.toLocalDate(zone)?.let {
                    !it.isBefore(today) && !it.isAfter(weekEnd)
                } == true
                ReminderTimeFilter.PAST -> isPastAlarm(alarm, runtime, now)
            }
            if (!matchesTime) return@mapNotNull null

            val row = buildReminderRowUi(alarm, runtime, referenceTime, now, zone)
            if (normalizedQuery.isNotBlank() && !matchesSearch(row, normalizedQuery)) {
                return@mapNotNull null
            }
            ComputedReminder(
                alarm = alarm,
                runtime = runtime,
                referenceTime = referenceTime,
                row = row
            )
        }
        .sortedBy { it.referenceTime ?: Long.MAX_VALUE }

    return ReminderInboxProjection(
        filteredAlarms = computed.map { it.alarm },
        sections = buildReminderSections(computed, now, zone)
    )
}

private fun List<Alarm>.filterBy(typeFilter: ReminderTypeFilter): List<Alarm> = filter { alarm ->
    when (typeFilter) {
        ReminderTypeFilter.ALL -> true
        ReminderTypeFilter.NORMAL -> alarm.type != AlarmType.ANNIVERSARY && alarm.type != AlarmType.COUNTDOWN
        ReminderTypeFilter.ANNIVERSARY -> alarm.type == AlarmType.ANNIVERSARY
        ReminderTypeFilter.COUNTDOWN -> alarm.type == AlarmType.COUNTDOWN
    }
}

private fun buildReminderRowUi(
    alarm: Alarm,
    runtime: CountdownRuntime?,
    referenceTime: Long?,
    now: Long,
    zone: ZoneId
): ReminderRowUi {
    val isCountdown = alarm.type == AlarmType.COUNTDOWN
    val isRunningCountdown = isCountdown && runtime?.status == CountdownStatus.RUNNING
    val displayTime = if (isCountdown) {
        formatDuration(runtime?.remainingAt(now) ?: alarm.durationSec ?: 0)
    } else {
        formatHm(referenceTime ?: alarm.triggerTime, zone)
    }
    return ReminderRowUi(
        alarm = alarm,
        displayTitle = alarm.title.ifBlank { if (isCountdown) "倒计时" else "闹钟" },
        displayTime = displayTime,
        subtitle = reminderSubtitle(alarm, runtime, referenceTime, now, zone),
        typeLabel = alarmTypeLabel(alarm),
        supportsNextActions = alarm.type != AlarmType.ONCE && !isCountdown,
        isPast = isPastAlarm(alarm, runtime, now),
        isQuietReminder = alarm.alertPolicy == AlertPolicy.QUIET_REMINDER,
        hasAdvanceNotify = AdvanceNotifyHelper.supportsAdvanceNotify(alarm.type) &&
            AdvanceNotifyHelper.parseDays(alarm.advanceNotifyDays).isNotEmpty(),
        isCountdown = isCountdown,
        isRunningCountdown = isRunningCountdown
    )
}

private fun matchesSearch(row: ReminderRowUi, query: String): Boolean {
    val alarm = row.alarm
    return row.displayTitle.contains(query, ignoreCase = true) ||
        alarm.note.orEmpty().contains(query, ignoreCase = true) ||
        alarm.label.orEmpty().contains(query, ignoreCase = true) ||
        row.typeLabel.contains(query, ignoreCase = true) ||
        row.subtitle.contains(query, ignoreCase = true) ||
        row.displayTime.contains(query, ignoreCase = true)
}

private fun buildReminderSections(
    items: List<ComputedReminder>,
    now: Long,
    zone: ZoneId
): List<ReminderSection> {
    if (items.isEmpty()) return emptyList()

    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val tomorrow = today.plusDays(1)
    val weekEnd = today.plusDays(6)
    val monthEnd = today.plusDays(29)
    val yearEnd = today.plusDays(364)

    val countdowns = mutableListOf<ComputedReminder>()
    val todayItems = mutableListOf<ComputedReminder>()
    val tomorrowItems = mutableListOf<ComputedReminder>()
    val weekItems = mutableListOf<ComputedReminder>()
    val monthItems = mutableListOf<ComputedReminder>()
    val yearItems = mutableListOf<ComputedReminder>()
    val laterItems = mutableListOf<ComputedReminder>()
    val pastItems = mutableListOf<ComputedReminder>()

    items.forEach { item ->
        if (item.row.isRunningCountdown) {
            countdowns += item
            return@forEach
        }

        if (isPastAlarm(item.alarm, item.runtime, now)) {
            pastItems += item
            return@forEach
        }

        val triggerDate = item.referenceTime?.toLocalDate(zone) ?: return@forEach
        when {
            triggerDate == today -> todayItems += item
            triggerDate == tomorrow -> tomorrowItems += item
            triggerDate <= weekEnd -> weekItems += item
            triggerDate <= monthEnd -> monthItems += item
            triggerDate <= yearEnd -> yearItems += item
            else -> laterItems += item
        }
    }

    fun MutableList<ReminderSection>.addSection(key: String, title: String, list: List<ComputedReminder>) {
        if (list.isNotEmpty()) {
            add(
                ReminderSection(
                    key = key,
                    title = title,
                    alarms = list.map { it.alarm },
                    items = list.map { it.row }
                )
            )
        }
    }

    return buildList {
        addSection("countdown", "进行中的倒计时", countdowns)
        addSection("today", "今天", todayItems)
        addSection("tomorrow", "明天", tomorrowItems)
        addSection("week", "一周内", weekItems)
        addSection("month", "一月内", monthItems)
        addSection("year", "一年内", yearItems)
        addSection("later", "一年以后", laterItems)
        addSection("past", "已过期", pastItems)
    }
}

private fun reminderReferenceTime(
    alarm: Alarm,
    runtime: CountdownRuntime?,
    now: Long
): Long? = when (alarm.type) {
    AlarmType.COUNTDOWN -> when (runtime?.status) {
        CountdownStatus.RUNNING -> runtime.endAt ?: alarm.triggerTime
        CountdownStatus.PAUSED -> now + runtime.remainingSec * 1000L
        null -> alarm.triggerTime
    }
    AlarmType.ONCE -> alarm.triggerTime
    else -> ReminderScheduleResolver.nextTrigger(alarm, now) ?: alarm.triggerTime
}

private fun isPastAlarm(
    alarm: Alarm,
    runtime: CountdownRuntime?,
    now: Long
): Boolean = when (alarm.type) {
    AlarmType.COUNTDOWN -> runtime?.status != CountdownStatus.RUNNING &&
        (alarm.triggerTime ?: Long.MAX_VALUE) <= now
    AlarmType.ONCE -> (alarm.triggerTime ?: Long.MAX_VALUE) <= now
    else -> false
}

private fun Long.toLocalDate(zone: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(this).atZone(zone).toLocalDate()

private fun reminderSubtitle(
    alarm: Alarm,
    runtime: CountdownRuntime?,
    referenceTime: Long?,
    now: Long,
    zone: ZoneId
): String {
    val base = when (alarm.type) {
        AlarmType.ONCE -> formatCompactDate(alarm.triggerTime, now, zone)
        AlarmType.COUNTDOWN -> return when (runtime?.status) {
            CountdownStatus.RUNNING -> "剩余 ${formatDuration(runtime.remainingAt(now))}"
            CountdownStatus.PAUSED -> "已暂停 ${formatDuration(runtime.remainingSec)}"
            null -> "倒计时 ${formatDuration(alarm.durationSec ?: 0)}"
        }
        AlarmType.WEEKLY -> {
            if (alarm.scheduleMode == ScheduleMode.WORKDAY_CN) {
                "法定工作日"
            } else {
                weekdaysText(alarm.repeatWeekdays)
            }
        }
        AlarmType.MONTHLY -> monthDaysTextFixed(alarm.repeatMonthDays, alarm.intervalMonths)
        AlarmType.ANNIVERSARY -> {
            val prefix = when (alarm.anniversaryCalendar) {
                CalendarType.LUNAR -> "农历"
                CalendarType.SOLAR -> "公历"
            }
            "$prefix${formatMonthDay(alarm.triggerTime, zone)}"
        }
    }
    val relative = relativeHint(alarm, runtime, referenceTime, now, zone)
    return when {
        base.isBlank() -> relative.orEmpty()
        relative.isNullOrBlank() -> base
        else -> "$base · $relative"
    }
}

internal fun relativeHint(
    alarm: Alarm,
    runtime: CountdownRuntime?,
    referenceTime: Long?,
    now: Long,
    zone: ZoneId
): String? {
    if (isPastAlarm(alarm, runtime, now)) return "已过期"
    if (!alarm.enabled) return null
    val target = referenceTime ?: return null
    val diffMs = target - now
    if (diffMs <= 0L) return "即将提醒"
    val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    val targetDate = Instant.ofEpochMilli(target).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(today, targetDate)
    return when {
        diffMs < 60_000L -> "1分钟内"
        diffMs < 3_600_000L -> "${(diffMs + 59_999L) / 60_000L}分钟后"
        days == 0L -> "${diffMs / 3_600_000L}小时后"
        days == 1L -> "明天"
        days == 2L -> "后天"
        else -> "${days}天后"
    }
}

private fun formatCompactDate(epoch: Long?, now: Long, zone: ZoneId): String {
    if (epoch == null) return "--"
    val date = Instant.ofEpochMilli(epoch).atZone(zone).toLocalDate()
    val currentYear = Instant.ofEpochMilli(now).atZone(zone).year
    return if (date.year == currentYear) {
        date.format(sameYearDateFormatter)
    } else {
        date.format(sectionDateFormatter)
    }
}

private fun alarmTypeLabel(alarm: Alarm): String = when (alarm.type) {
    AlarmType.ONCE -> "单次"
    AlarmType.COUNTDOWN -> "倒计时"
    AlarmType.WEEKLY -> if (alarm.scheduleMode == ScheduleMode.WORKDAY_CN) "工作日" else "每周"
    AlarmType.MONTHLY -> if (alarm.intervalMonths > 1) "每 ${alarm.intervalMonths} 月" else "每月"
    AlarmType.ANNIVERSARY -> if (alarm.intervalYears > 1) "每 ${alarm.intervalYears} 年" else "每年"
}

private val WEEKDAY_NAMES = arrayOf("周日", "周一", "周二", "周三", "周四", "周五", "周六")

private fun weekdaysText(bits: Int): String {
    if (bits == 0) return ""
    if ((bits and 0x7F) == 0x7F) return "每天"
    return buildString {
        for (i in 0..6) {
            if ((bits and (1 shl i)) != 0) {
                if (isNotEmpty()) append(' ')
                append(WEEKDAY_NAMES[i])
            }
        }
    }
}

private fun monthDaysTextFixed(bits: Int, intervalMonths: Int): String {
    if (bits == 0) return ""
    val days = buildString {
        for (day in 1..31) {
            if ((bits and (1 shl day)) != 0) {
                if (isNotEmpty()) append(' ')
                append(day)
            }
        }
    }
    if (days.isEmpty()) return ""
    val prefix = if (intervalMonths > 1) "每${intervalMonths}月" else "每月"
    return "${prefix}${days}日"
}

private fun formatHm(epoch: Long?, zone: ZoneId): String =
    if (epoch == null) "--:--" else Instant.ofEpochMilli(epoch).atZone(zone).format(timeFormatter)

private fun formatMonthDay(epoch: Long?, zone: ZoneId): String =
    Instant.ofEpochMilli(epoch ?: 0L).atZone(zone).format(monthDayFormatter)

private fun formatDuration(totalSec: Int): String {
    val hours = totalSec / 3600
    val minutes = (totalSec % 3600) / 60
    val seconds = totalSec % 60
    return "%02d:%02d:%02d".format(hours, minutes, seconds)
}

private fun Set<Long>.toggle(id: Long): Set<Long> =
    if (id in this) this - id else this + id
