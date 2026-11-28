package com.smartclock.ui.finance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartclock.data.local.SessionStore
import com.smartclock.data.local.SmsScanMeta
import com.smartclock.data.repository.AlarmRepository
import com.smartclock.data.repository.SmsFinanceRepository
import com.smartclock.domain.model.BankSpendSummary
import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.MonthlySpendSummary
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.SmsTransaction
import com.smartclock.domain.model.SmsTxType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

enum class FinanceTab(val label: String) {
    BILLS("待付款账单"),
    ANALYTICS("消费统计")
}

data class BillRowUi(
    val bill: SmsBill,
    val isActionable: Boolean,
    val hasActiveReminder: Boolean
)

data class SmsFinanceUiState(
    val isScanning: Boolean = false,
    val scanMeta: SmsScanMeta = SmsScanMeta(),
    val actionableBills: List<BillRowUi> = emptyList(),
    val historyBills: List<BillRowUi> = emptyList(),
    val selectedCategory: BillCategory? = null,
    val analyticsMode: SmsTxType = SmsTxType.SPEND,
    val selectedMonth: String? = null, // null means "全部月份"
    val availableMonths: List<String> = emptyList(),
    val monthlyTotals: List<MonthlySpendSummary> = emptyList(),
    val bankSummaries: List<BankSpendSummary> = emptyList(),
    val periodTransactions: List<SmsTransaction> = emptyList(),
    val periodTotalCents: Long = 0L,
    val periodTxCount: Int = 0,
    val previousMonthTotalCents: Long? = null
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SmsFinanceViewModel @Inject constructor(
    private val financeRepo: SmsFinanceRepository,
    private val alarmRepo: AlarmRepository,
    sessionStore: SessionStore
) : ViewModel() {

    private val _isScanning = MutableStateFlow(false)
    private val _selectedCategory = MutableStateFlow<BillCategory?>(null)
    private val _analyticsMode = MutableStateFlow(SmsTxType.SPEND)
    private val _selectedMonth = MutableStateFlow<String?>(YearMonth.now().toString())
    private val _monthUserPicked = MutableStateFlow(false)

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    private val activeAlarmIdsFlow: StateFlow<Set<Long>> =
        sessionStore.userIdFlow
            .flatMapLatest { uid -> alarmRepo.observeAlarms(uid) }
            .map { list -> list.filter { it.enabled && it.status == 0 }.mapTo(hashSetOf()) { it.id } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val monthlyTotalsFlow = _analyticsMode.flatMapLatest { mode ->
        financeRepo.observeMonthlyTotals(mode)
    }

    private val effectiveMonthFlow = combine(
        monthlyTotalsFlow,
        _selectedMonth,
        _monthUserPicked
    ) { monthly, selected, userPicked ->
        val months = monthly.map { it.txMonth }
        when {
            months.isEmpty() -> null
            userPicked -> if (selected == null || selected in months) selected else months.first()
            selected != null && selected in months -> selected
            else -> months.first()
        }
    }

    private val bankSummariesFlow = combine(_analyticsMode, effectiveMonthFlow) { mode, month ->
        mode to month
    }.flatMapLatest { (mode, month) ->
        if (month == null) {
            financeRepo.observeBankTotalsAll(mode)
        } else {
            financeRepo.observeBankTotalsForMonth(mode, month)
        }
    }

    private val periodTransactionsFlow = combine(_analyticsMode, effectiveMonthFlow) { mode, month ->
        mode to month
    }.flatMapLatest { (mode, month) ->
        if (month == null) {
            financeRepo.observeAllTransactions(mode)
        } else {
            financeRepo.observeTransactionsForMonth(mode, month)
        }
    }

    private val billsUiFlow = combine(
        financeRepo.observeAllBills(),
        activeAlarmIdsFlow,
        _selectedCategory
    ) { bills, activeAlarmIds, selectedCat ->
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val rows = bills.map { bill ->
            val actionable = isActionable(bill, today, zone)
            val hasActive = bill.linkedAlarmId != null && bill.linkedAlarmId in activeAlarmIds
            BillRowUi(
                bill = bill,
                isActionable = actionable,
                hasActiveReminder = hasActive
            )
        }
        val filtered = if (selectedCat == null) rows else rows.filter { it.bill.category == selectedCat }
        val actionableList = filtered
            .filter { it.isActionable }
            .sortedWith(
                compareBy<BillRowUi>(
                    { it.bill.dueDate != null }, // null (urgent) first? Wait: put urgent/soonest first
                    { it.bill.dueDate ?: LocalDate.MIN },
                    { -it.bill.smsDate }
                )
            )
        val historyList = filtered
            .filter { !it.isActionable }
            .sortedWith(
                compareByDescending<BillRowUi> { it.bill.dueDate?.toEpochDay() ?: 0L }
                    .thenByDescending { it.bill.smsDate }
            )
        Triple(actionableList, historyList, selectedCat)
    }

    val uiState: StateFlow<SmsFinanceUiState> = combine(
        _isScanning,
        financeRepo.scanMeta,
        billsUiFlow,
        combine(
            _analyticsMode,
            effectiveMonthFlow,
            monthlyTotalsFlow,
            bankSummariesFlow,
            periodTransactionsFlow
        ) { mode, effectiveMonth, monthly, banks, txs ->
            AnalyticsSnapshot(mode, effectiveMonth, monthly, banks, txs)
        }
    ) { scanning, meta, billsTriple, analytics ->
        val (actionable, history, selectedCat) = billsTriple
        val months = analytics.monthly.map { it.txMonth }
        val totalCents = analytics.banks.sumOf { it.totalCents }
        val totalCount = analytics.banks.sumOf { it.txCount }
        val prevMonthTotal = analytics.effectiveMonth?.let { curMonth ->
            val idx = months.indexOf(curMonth)
            if (idx >= 0 && idx + 1 < analytics.monthly.size) {
                analytics.monthly[idx + 1].totalCents
            } else {
                null
            }
        }
        SmsFinanceUiState(
            isScanning = scanning,
            scanMeta = meta,
            actionableBills = actionable,
            historyBills = history,
            selectedCategory = selectedCat,
            analyticsMode = analytics.mode,
            selectedMonth = analytics.effectiveMonth,
            availableMonths = months,
            monthlyTotals = analytics.monthly.take(12),
            bankSummaries = analytics.banks,
            periodTransactions = analytics.txs,
            periodTotalCents = totalCents,
            periodTxCount = totalCount,
            previousMonthTotalCents = prevMonthTotal
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SmsFinanceUiState())

    fun scanSms(monthsBack: Int = 12) {
        if (_isScanning.value) return
        viewModelScope.launch {
            _isScanning.value = true
            runCatching {
                financeRepo.scanLocalSms(monthsBack = monthsBack)
            }.onSuccess { result ->
                val windowText = if (monthsBack > 0) "最近${monthsBack}个月" else "全部历史"
                val paidHint = if (result.autoReconciledPaidCount > 0) {
                    "，自动核销已还 ${result.autoReconciledPaidCount} 笔"
                } else {
                    ""
                }
                _messages.emit(
                    "已扫描${windowText} ${result.scannedSmsCount} 条短信：识别 ${result.billCount} 条账单、${result.transactionCount} 条消费记录$paidHint"
                )
            }.onFailure { err ->
                _messages.emit("扫描失败：${err.message ?: "请检查短信权限"}")
            }
            _isScanning.value = false
        }
    }

    fun selectCategory(category: BillCategory?) {
        _selectedCategory.value = category
    }

    fun selectAnalyticsMode(mode: SmsTxType) {
        _analyticsMode.value = mode
        _monthUserPicked.value = false
    }

    fun selectMonth(month: String?) {
        _monthUserPicked.value = true
        _selectedMonth.value = month
    }

    fun stepMonth(deltaOlder: Int) {
        val months = uiState.value.availableMonths
        if (months.isEmpty()) return
        val current = uiState.value.selectedMonth
        if (current == null) {
            selectMonth(months.first())
            return
        }
        val idx = months.indexOf(current)
        if (idx < 0) {
            selectMonth(months.first())
            return
        }
        val nextIdx = (idx + deltaOlder).coerceIn(0, months.lastIndex)
        selectMonth(months[nextIdx])
    }

    fun createReminderForBill(bill: SmsBill) {
        viewModelScope.launch {
            runCatching {
                financeRepo.createReminderForBill(bill)
            }.onSuccess {
                val hint = bill.dueDate?.minusDays(1)?.let { "${it.monthValue}月${it.dayOfMonth}日 09:00" } ?: "近期"
                _messages.emit("已设提醒：${bill.institution}（$hint）")
            }.onFailure {
                _messages.emit("创建提醒失败，请重试")
            }
        }
    }

    fun createRemindersForAllActionable() {
        val targets = uiState.value.actionableBills
            .filter { !it.hasActiveReminder }
            .map { it.bill }
        if (targets.isEmpty()) {
            viewModelScope.launch { _messages.emit("所有待付款账单均已设置提醒") }
            return
        }
        viewModelScope.launch {
            runCatching {
                financeRepo.createRemindersForBills(targets)
            }.onSuccess { res ->
                _messages.emit("已批量生成 ${res.createdCount} 条到期前一天提醒")
            }.onFailure {
                _messages.emit("批量生成提醒失败，请重试")
            }
        }
    }

    fun setBillPaid(bill: SmsBill, paid: Boolean) {
        viewModelScope.launch {
            runCatching {
                financeRepo.setBillPaid(bill, paid)
            }.onSuccess {
                _messages.emit(if (paid) "已标记为已付并关闭关联提醒" else "已恢复为待付款")
            }
        }
    }

    private fun isActionable(bill: SmsBill, today: LocalDate, zone: ZoneId): Boolean {
        if (bill.isPaid) return false
        val due = bill.dueDate
        if (due != null) {
            return !due.isBefore(today.minusDays(14))
        }
        val smsDate = Instant.ofEpochMilli(bill.smsDate).atZone(zone).toLocalDate()
        return !smsDate.isBefore(today.minusDays(30))
    }

    private data class AnalyticsSnapshot(
        val mode: SmsTxType,
        val effectiveMonth: String?,
        val monthly: List<MonthlySpendSummary>,
        val banks: List<BankSpendSummary>,
        val txs: List<SmsTransaction>
    )
}
