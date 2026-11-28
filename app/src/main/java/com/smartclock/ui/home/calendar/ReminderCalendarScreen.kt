package com.smartclock.ui.home.calendar

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.CalendarToday
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Today
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.formatMoney
import com.smartclock.ui.alarm.AlarmViewModel
import com.smartclock.ui.component.BrandAction
import com.smartclock.ui.component.EmptyState
import com.smartclock.ui.component.PageHero
import com.smartclock.ui.component.TimelyBrandBar
import com.smartclock.util.TimeFormat
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class CalendarViewMode(val label: String) {
    MONTH("月"),
    WEEK("周"),
    DAY("日")
}

private val HolidayRestColor = Color(0xFF1B9E5A)
private val HolidayWorkColor = Color(0xFFD9534F)
private val BillDueBadgeColor = Color(0xFFD97706)

@Composable
fun ReminderCalendarScreen(
    selectedDate: LocalDate = LocalDate.now(),
    onSelectDate: (LocalDate) -> Unit = {},
    onEdit: (Long) -> Unit,
    onOpenSmsFinance: () -> Unit = {},
    modifier: Modifier = Modifier,
    vm: AlarmViewModel = hiltViewModel()
) {
    val alarms by vm.alarms.collectAsStateWithLifecycle()
    val unpaidBills by vm.unpaidBills.collectAsStateWithLifecycle()
    val today = remember { LocalDate.now() }
    var currentMonth by remember { mutableStateOf(YearMonth.from(selectedDate)) }
    var viewMode by remember { mutableStateOf(CalendarViewMode.MONTH) }

    val billsByDate = remember(unpaidBills) {
        unpaidBills
            .filter { it.dueDate != null }
            .groupBy { it.dueDate!! }
    }
    val selectedDayBills = remember(billsByDate, selectedDate) {
        billsByDate[selectedDate].orEmpty()
    }

    LaunchedEffect(selectedDate) {
        val selectedMonth = YearMonth.from(selectedDate)
        if (viewMode == CalendarViewMode.MONTH && currentMonth != selectedMonth) {
            currentMonth = selectedMonth
        }
    }

    val jumpToToday = {
        val nowDate = LocalDate.now()
        onSelectDate(nowDate)
        currentMonth = YearMonth.from(nowDate)
    }
    val isViewingToday = selectedDate == today && currentMonth == YearMonth.from(today)

    val zone = ZoneId.systemDefault()
    val range = remember(viewMode, selectedDate, currentMonth) {
        when (viewMode) {
            CalendarViewMode.MONTH -> {
                val start = currentMonth.atDay(1)
                val end = currentMonth.plusMonths(1).atDay(1)
                start to end
            }

            CalendarViewMode.WEEK -> {
                val weekStart = selectedDate.minusDays((selectedDate.dayOfWeek.value - 1).toLong())
                weekStart to weekStart.plusDays(7)
            }

            CalendarViewMode.DAY -> selectedDate to selectedDate.plusDays(1)
        }
    }

    val occurrences by produceState(
        initialValue = emptyList<CalendarOccurrence>(),
        alarms,
        range
    ) {
        value = withContext(Dispatchers.Default) {
            CalendarOccurrenceCalculator.expand(
                alarms = alarms,
                startInclusive = range.first.atStartOfDay(zone).toInstant().toEpochMilli(),
                endExclusive = range.second.atStartOfDay(zone).toInstant().toEpochMilli()
            )
        }
    }

    val dayMetaByDate by produceState(
        initialValue = emptyMap<LocalDate, CalendarDayMeta>(),
        range
    ) {
        value = withContext(Dispatchers.Default) {
            buildMap {
                var cursor = range.first
                while (cursor.isBefore(range.second)) {
                    put(cursor, CalendarLunarHelper.metaFor(cursor))
                    cursor = cursor.plusDays(1)
                }
            }
        }
    }

    val selectedDayMeta = remember(selectedDate, dayMetaByDate) {
        dayMetaByDate[selectedDate] ?: CalendarLunarHelper.metaFor(selectedDate)
    }

    val occurrenceByDate = remember(occurrences, zone) {
        occurrences.groupBy { Instant.ofEpochMilli(it.triggerAt).atZone(zone).toLocalDate() }
    }
    val selectedDayOccurrences = remember(occurrenceByDate, selectedDate) {
        occurrenceByDate[selectedDate].orEmpty()
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            TimelyBrandBar(
                trailingActions = listOf(
                    BrandAction(
                        icon = Icons.Default.Today,
                        contentDescription = "回到今天",
                        onClick = jumpToToday
                    )
                )
            )
        }

        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                PageHero(
                    title = "日历",
                    modifier = Modifier.weight(1f)
                )
                if (!isViewingToday) {
                    Surface(
                        onClick = jumpToToday,
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                        contentColor = MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = "回到今天",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }

        item {
            MonthSwitcherCard(
                title = when (viewMode) {
                    CalendarViewMode.MONTH -> currentMonth.format(MONTH_FORMAT)
                    CalendarViewMode.WEEK -> {
                        val weekStart = range.first
                        val weekEnd = range.second.minusDays(1)
                        "${weekStart.format(SHORT_DATE_FORMAT)} - ${weekEnd.format(SHORT_DATE_FORMAT)}"
                    }

                    CalendarViewMode.DAY -> selectedDate.format(DAY_TITLE_FORMAT)
                },
                onPrevious = {
                    when (viewMode) {
                        CalendarViewMode.MONTH -> {
                            currentMonth = currentMonth.minusMonths(1)
                            onSelectDate(currentMonth.atDay(1))
                        }

                        CalendarViewMode.WEEK -> onSelectDate(selectedDate.minusWeeks(1))
                        CalendarViewMode.DAY -> onSelectDate(selectedDate.minusDays(1))
                    }
                },
                onNext = {
                    when (viewMode) {
                        CalendarViewMode.MONTH -> {
                            currentMonth = currentMonth.plusMonths(1)
                            onSelectDate(currentMonth.atDay(1))
                        }

                        CalendarViewMode.WEEK -> onSelectDate(selectedDate.plusWeeks(1))
                        CalendarViewMode.DAY -> onSelectDate(selectedDate.plusDays(1))
                    }
                }
            )
        }

        item {
            ModeSwitchRow(
                viewMode = viewMode,
                onChange = {
                    viewMode = it
                    if (it == CalendarViewMode.MONTH) {
                        currentMonth = YearMonth.from(selectedDate)
                    }
                }
            )
        }

        when (viewMode) {
            CalendarViewMode.MONTH -> {
                item {
                    MonthViewCard(
                        currentMonth = currentMonth,
                        today = today,
                        selectedDate = selectedDate,
                        occurrenceByDate = occurrenceByDate,
                        billsByDate = billsByDate,
                        dayMetaByDate = dayMetaByDate,
                        onSelectDate = onSelectDate
                    )
                }
                item {
                    SelectedDayCard(
                        selectedDate = selectedDate,
                        dayMeta = selectedDayMeta,
                        occurrences = selectedDayOccurrences,
                        dueBills = selectedDayBills,
                        onEdit = onEdit,
                        onOpenSmsFinance = onOpenSmsFinance
                    )
                }
            }

            CalendarViewMode.WEEK -> {
                item {
                    WeekViewCard(
                        today = today,
                        selectedDate = selectedDate,
                        occurrenceByDate = occurrenceByDate,
                        billsByDate = billsByDate,
                        dayMetaByDate = dayMetaByDate,
                        onSelectDate = onSelectDate,
                        onEdit = onEdit
                    )
                }
            }

            CalendarViewMode.DAY -> {
                item {
                    DayViewCard(
                        selectedDate = selectedDate,
                        dayMeta = selectedDayMeta,
                        occurrences = selectedDayOccurrences,
                        dueBills = selectedDayBills,
                        onEdit = onEdit,
                        onOpenSmsFinance = onOpenSmsFinance
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthSwitcherCard(
    title: String,
    onPrevious: () -> Unit,
    onNext: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            IconButton(onClick = onPrevious) {
                Icon(
                    imageVector = Icons.Default.ChevronLeft,
                    contentDescription = "上一个"
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            IconButton(onClick = onNext) {
                Icon(
                    imageVector = Icons.Default.ChevronRight,
                    contentDescription = "下一个"
                )
            }
        }
    }
}

@Composable
private fun ModeSwitchRow(
    viewMode: CalendarViewMode,
    onChange: (CalendarViewMode) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        CalendarViewMode.entries.forEach { mode ->
            Surface(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onChange(mode) },
                shape = MaterialTheme.shapes.medium,
                color = if (viewMode == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                contentColor = if (viewMode == mode) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(
                    1.dp,
                    if (viewMode == mode) Color.Transparent else MaterialTheme.colorScheme.outlineVariant
                )
            ) {
                Box(
                    modifier = Modifier.padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthViewCard(
    currentMonth: YearMonth,
    today: LocalDate,
    selectedDate: LocalDate,
    occurrenceByDate: Map<LocalDate, List<CalendarOccurrence>>,
    billsByDate: Map<LocalDate, List<SmsBill>>,
    dayMetaByDate: Map<LocalDate, CalendarDayMeta>,
    onSelectDate: (LocalDate) -> Unit
) {
    val cells = remember(currentMonth) { buildMonthCells(currentMonth) }
    val rows = remember(cells) { buildMonthRows(cells) }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
            WeekdayHeader()
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                rows.forEach { week ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        week.forEach { date ->
                            CalendarCell(
                                date = date,
                                inMonth = date?.month == currentMonth.month,
                                isToday = date == today,
                                isSelected = date == selectedDate,
                                count = date?.let { occurrenceByDate[it]?.size ?: 0 } ?: 0,
                                billCount = date?.let { billsByDate[it]?.size ?: 0 } ?: 0,
                                meta = date?.let { dayMetaByDate[it] },
                                modifier = Modifier.weight(1f),
                                onClick = { date?.let(onSelectDate) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekViewCard(
    today: LocalDate,
    selectedDate: LocalDate,
    occurrenceByDate: Map<LocalDate, List<CalendarOccurrence>>,
    billsByDate: Map<LocalDate, List<SmsBill>>,
    dayMetaByDate: Map<LocalDate, CalendarDayMeta>,
    onSelectDate: (LocalDate) -> Unit,
    onEdit: (Long) -> Unit
) {
    val weekStart = selectedDate.minusDays((selectedDate.dayOfWeek.value - 1).toLong())
    val days = (0..6).map { weekStart.plusDays(it.toLong()) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
            WeekdayHeader()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                days.forEach { day ->
                    CalendarCell(
                        date = day,
                        inMonth = true,
                        isToday = day == today,
                        isSelected = day == selectedDate,
                        count = occurrenceByDate[day]?.size ?: 0,
                        billCount = billsByDate[day]?.size ?: 0,
                        meta = dayMetaByDate[day],
                        modifier = Modifier.weight(1f),
                        onClick = { onSelectDate(day) }
                    )
                }
            }

            val weekOccurrences = days.flatMap { occurrenceByDate[it].orEmpty() }
            if (weekOccurrences.isEmpty()) {
                EmptyState(
                    text = "这一周还没有安排提醒",
                    icon = Icons.Default.CalendarMonth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp, bottom = 8.dp)
                )
            } else {
                Column(modifier = Modifier.padding(top = 18.dp, start = 4.dp, end = 4.dp)) {
                    days.forEach { day ->
                        val dayOccurrences = occurrenceByDate[day].orEmpty()
                        if (dayOccurrences.isNotEmpty()) {
                            Text(
                                text = day.format(DAY_TITLE_FORMAT),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(top = 8.dp, bottom = 6.dp)
                            )
                            dayOccurrences.forEach { occurrence ->
                                OccurrenceCard(occurrence = occurrence, onEdit = onEdit)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayViewCard(
    selectedDate: LocalDate,
    dayMeta: CalendarDayMeta,
    occurrences: List<CalendarOccurrence>,
    dueBills: List<SmsBill>,
    onEdit: (Long) -> Unit,
    onOpenSmsFinance: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(horizontal = 18.dp, vertical = 18.dp)) {
            Text(
                text = selectedDate.format(DAY_TITLE_FORMAT),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = buildString {
                    append("${dayMeta.fullLunarDate} · 提醒 ${occurrences.size} 条")
                    if (dueBills.isNotEmpty()) append(" · 到期账单 ${dueBills.size} 笔")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )

            if (dueBills.isNotEmpty()) {
                CalendarDueBillsBlock(
                    dueBills = dueBills,
                    onOpenSmsFinance = onOpenSmsFinance,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            if (occurrences.isEmpty() && dueBills.isEmpty()) {
                EmptyState(
                    text = "这一天很轻松，没有安排提醒哦",
                    icon = Icons.Default.CalendarToday,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 24.dp)
                )
            } else if (occurrences.isNotEmpty()) {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    occurrences.forEach { occurrence ->
                        OccurrenceCard(occurrence = occurrence, onEdit = onEdit)
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedDayCard(
    selectedDate: LocalDate,
    dayMeta: CalendarDayMeta,
    occurrences: List<CalendarOccurrence>,
    dueBills: List<SmsBill>,
    onEdit: (Long) -> Unit,
    onOpenSmsFinance: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Box(
                        modifier = Modifier.size(48.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.CalendarToday,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 14.dp)
                ) {
                    Text(
                        text = selectedDate.format(DAY_TITLE_FORMAT),
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = buildString {
                            append("${dayMeta.fullLunarDate} · 提醒 ${occurrences.size} 条")
                            if (dueBills.isNotEmpty()) append(" · 到期账单 ${dueBills.size} 笔")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }

            if (dueBills.isNotEmpty()) {
                CalendarDueBillsBlock(
                    dueBills = dueBills,
                    onOpenSmsFinance = onOpenSmsFinance,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            if (occurrences.isEmpty() && dueBills.isEmpty()) {
                EmptyState(
                    text = "这一天很轻松\n点击右下角 + 可直接为当天建提醒",
                    icon = Icons.Default.CalendarMonth,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 22.dp, bottom = 8.dp)
                )
            } else if (occurrences.isNotEmpty()) {
                Column(modifier = Modifier.padding(top = 14.dp)) {
                    occurrences.forEach { occurrence ->
                        OccurrenceCard(occurrence = occurrence, onEdit = onEdit)
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarDueBillsBlock(
    dueBills: List<SmsBill>,
    onOpenSmsFinance: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onOpenSmsFinance),
        shape = RoundedCornerShape(14.dp),
        color = BillDueBadgeColor.copy(alpha = 0.10f),
        border = BorderStroke(1.dp, BillDueBadgeColor.copy(alpha = 0.28f))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "当日到期账单（${dueBills.size} 笔）",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    color = BillDueBadgeColor
                )
                Text(
                    text = "去账单页 ›",
                    style = MaterialTheme.typography.labelMedium,
                    color = BillDueBadgeColor
                )
            }
            dueBills.forEach { bill ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${bill.category.label} · ${bill.displayTitle}",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = if (bill.effectiveDueCents > 0L) formatMoney(bill.effectiveDueCents, bill.currency) else "待续费",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
private fun WeekdayHeader() {
    val labels = listOf("一", "二", "三", "四", "五", "六", "日")
    Row(modifier = Modifier.fillMaxWidth()) {
        labels.forEach { label ->
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun CalendarCell(
    date: LocalDate?,
    inMonth: Boolean,
    isToday: Boolean,
    isSelected: Boolean,
    count: Int,
    billCount: Int,
    meta: CalendarDayMeta?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val background = when {
        isSelected -> MaterialTheme.colorScheme.primary
        isToday -> MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
        else -> Color.Transparent
    }
    val cellShape = RoundedCornerShape(14.dp)
    val dayTextColor = when {
        !inMonth || date == null -> MaterialTheme.colorScheme.outline
        isSelected -> MaterialTheme.colorScheme.onPrimary
        isToday -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val lunarTextColor = when {
        !inMonth || date == null -> MaterialTheme.colorScheme.outline.copy(alpha = 0.65f)
        isSelected -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.88f)
        meta?.isSpecialLabel == true -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .height(56.dp)
            .clip(cellShape)
            .background(background)
            .then(
                if (isToday && !isSelected) {
                    Modifier.border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.45f),
                        shape = cellShape
                    )
                } else {
                    Modifier
                }
            )
            .clickable(enabled = date != null, onClick = onClick)
            .padding(vertical = 4.dp, horizontal = 2.dp)
    ) {
        if (date != null) {
            if (billCount > 0) {
                Text(
                    text = "账",
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary else BillDueBadgeColor,
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(start = 2.dp)
                )
            }
            val badge = meta?.holidayBadge
            if (badge != null) {
                val badgeColor = when {
                    isSelected -> MaterialTheme.colorScheme.onPrimary
                    badge == HolidayBadge.REST -> HolidayRestColor
                    else -> HolidayWorkColor
                }
                Text(
                    text = if (badge == HolidayBadge.REST) "休" else "班",
                    color = badgeColor,
                    fontSize = 8.sp,
                    lineHeight = 9.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 2.dp)
                )
            }

            Column(
                modifier = Modifier.align(Alignment.Center),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(
                    text = date.dayOfMonth.toString(),
                    color = dayTextColor,
                    fontSize = 15.sp,
                    lineHeight = 17.sp,
                    fontWeight = if (isSelected || isToday) FontWeight.Bold else FontWeight.Medium
                )
                Text(
                    text = meta?.lunarLabel.orEmpty(),
                    color = lunarTextColor,
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.padding(top = 1.dp)
                )
                Spacer(modifier = Modifier.height(3.dp))
                if (count > 0) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val dotCount = count.coerceAtMost(3)
                        val dotColor = if (isSelected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.primary
                        }
                        repeat(dotCount) {
                            Box(
                                modifier = Modifier
                                    .size(4.5.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                        }
                    }
                } else {
                    Spacer(modifier = Modifier.height(4.5.dp))
                }
            }
        }
    }
}

@Composable
private fun OccurrenceCard(
    occurrence: CalendarOccurrence,
    onEdit: (Long) -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .clickable { onEdit(occurrence.alarm.id) },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(
                    text = occurrence.alarm.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = TimeFormat.subtitle(occurrence.alarm),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
            Text(
                text = TimeFormat.hhmm(occurrence.triggerAt),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

private fun buildMonthCells(month: YearMonth): List<LocalDate?> {
    val firstDay = month.atDay(1)
    val offset = (firstDay.dayOfWeek.value - DayOfWeek.MONDAY.value + 7) % 7
    val days = (1..month.lengthOfMonth()).map { month.atDay(it) }
    return List(offset) { null } + days
}

private fun buildMonthRows(cells: List<LocalDate?>): List<List<LocalDate?>> =
    cells.chunked(7).map { row ->
        if (row.size == 7) row else row + List(7 - row.size) { null }
    }

private val MONTH_FORMAT = DateTimeFormatter.ofPattern("yyyy年M月", Locale.CHINA)
private val SHORT_DATE_FORMAT = DateTimeFormatter.ofPattern("M/d", Locale.CHINA)
private val DAY_TITLE_FORMAT = DateTimeFormatter.ofPattern("M月d日 EEE", Locale.CHINA)
