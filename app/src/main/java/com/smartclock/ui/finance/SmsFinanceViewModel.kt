package com.smartclock.ui.finance

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.smartclock.data.local.SessionStore
import com.smartclock.data.local.SmsScanMeta
import com.smartclock.data.repository.AlarmRepository
import com.smartclock.data.repository.SmsFinanceRepository
import com.smartclock.data.sync.FinanceSyncScheduler
import com.smartclock.domain.model.BankSpendSummary
import com.smartclock.domain.model.BillCategory
import com.smartclock.domain.model.EmailAccount
import com.smartclock.domain.model.EmailProvider
import com.smartclock.domain.model.MonthlySpendSummary
import com.smartclock.domain.model.SmsBill
import com.smartclock.domain.model.SmsTransaction
import com.smartclock.domain.model.SmsTxType
import com.smartclock.domain.model.approximateCnyCents
import com.smartclock.util.AllInSpendBreakdown
import com.smartclock.util.BudgetPaceStatus
import com.smartclock.util.CardCycleSortMode
import com.smartclock.util.CashflowForecastInsight
import com.smartclock.util.CoverageDiagnosis
import com.smartclock.util.CreditCardCycleAdvice
import com.smartclock.util.CreditCardCycleCalculator
import com.smartclock.util.CreditCardProfile
import com.smartclock.util.FinanceAnalyticsEngine
import com.smartclock.util.FinanceSearchResult
import com.smartclock.util.SpendDistributionInsight
import com.smartclock.util.SpendSceneRow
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
import java.util.Locale
import javax.inject.Inject

enum class FinanceTab(val label: String) {
    BILLS("待付款账单"),
    ANALYTICS("消费统计")
}

enum class AnalyticsScope(val label: String, val unit: String) {
    CREDIT_SPEND("信用卡逐笔", "笔"),
    ALL_SPEND("总消费（信+储）", "笔"),
    DEBIT_SPEND("储蓄卡消费", "笔"),
    BILL_SUMMARY("信用卡月账单", "期");

    val supportsDebitTransferToggle: Boolean
        get() = this == DEBIT_SPEND || this == ALL_SPEND

    fun resolveTxTypes(includeDebitTransfers: Boolean): List<SmsTxType> = when (this) {
        CREDIT_SPEND -> listOf(SmsTxType.SPEND)
        ALL_SPEND -> if (includeDebitTransfers) {
            listOf(SmsTxType.SPEND, SmsTxType.DEBIT_SPEND, SmsTxType.DEBIT_TRANSFER)
        } else {
            listOf(SmsTxType.SPEND, SmsTxType.DEBIT_SPEND)
        }
        DEBIT_SPEND -> if (includeDebitTransfers) {
            listOf(SmsTxType.DEBIT_SPEND, SmsTxType.DEBIT_TRANSFER)
        } else {
            listOf(SmsTxType.DEBIT_SPEND)
        }
        BILL_SUMMARY -> listOf(SmsTxType.BILL_SUMMARY)
    }
}

sealed interface FinanceUiEvent {
    data class Toast(val message: String) : FinanceUiEvent
    data class BillDismissed(val bill: SmsBill) : FinanceUiEvent
}

data class BillRowUi(
    val bill: SmsBill,
    val isActionable: Boolean,
    val hasActiveReminder: Boolean
)

data class EmailTestState(
    val testing: Boolean = false,
    val message: String? = null,
    val isSuccess: Boolean = false
)

data class BankFeeProgressUi(
    val bankName: String,
    val year: Int,
    val swipesThisYear: Int,
    val targetSwipes: Int
) {
    val isWaived: Boolean get() = targetSwipes > 0 && swipesThisYear >= targetSwipes
    val remainingSwipes: Int get() = (targetSwipes - swipesThisYear).coerceAtLeast(0)
}

data class AnnualSpendInsight(
    val total12mCents: Long = 0L,
    val monthlyAvgCents: Long = 0L,
    val activeMonthCount: Int = 0,
    val peakMonth: String? = null,
    val peakMonthCents: Long = 0L,
    val totalTxCount12m: Int = 0,
    val avgPerTxCents: Long = 0L
)

data class SubscriptionItemUi(
    val bill: SmsBill,
    val approxAnnualCnyCents: Long
)

data class SubscriptionCostOverview(
    val items: List<SubscriptionItemUi> = emptyList(),
    val approxAnnualTotalCnyCents: Long = 0L,
    val approxMonthlyTotalCnyCents: Long = 0L
)

data class SmsFinanceUiState(
    val isScanning: Boolean = false,
    val scanMeta: SmsScanMeta = SmsScanMeta(),
    val emailAccounts: List<EmailAccount> = emptyList(),
    val blockedSources: List<String> = emptyList(),
    val actionableBills: List<BillRowUi> = emptyList(),
    val historyBills: List<BillRowUi> = emptyList(),
    val dismissedBills: List<BillRowUi> = emptyList(),
    val selectedCategory: BillCategory? = null,
    val analyticsScope: AnalyticsScope = AnalyticsScope.CREDIT_SPEND,
    val includeDebitTransfers: Boolean = false,
    val selectedMonth: String? = null,
    val availableMonths: List<String> = emptyList(),
    val monthlyTotals: List<MonthlySpendSummary> = emptyList(),
    val bankSummaries: List<BankSpendSummary> = emptyList(),
    val periodTransactions: List<SmsTransaction> = emptyList(),
    val periodTotalCents: Long = 0L,
    val periodTxCount: Int = 0,
    val previousMonthTotalCents: Long? = null,
    val annualInsight: AnnualSpendInsight = AnnualSpendInsight(),
    val bankFeeProgressMap: Map<String, BankFeeProgressUi> = emptyMap(),
    val subscriptionOverview: SubscriptionCostOverview = SubscriptionCostOverview(),
    val cardCycleAdvices: List<CreditCardCycleAdvice> = emptyList(),
    val hiddenCardProfiles: List<CreditCardProfile> = emptyList(),
    val cardCycleSortMode: CardCycleSortMode = CardCycleSortMode.SHORTEST_SINCE_STATEMENT,
    val cashflowForecast: CashflowForecastInsight = CashflowForecastInsight(),
    val allInBreakdown: AllInSpendBreakdown = AllInSpendBreakdown(),
    val spendDistribution: SpendDistributionInsight = SpendDistributionInsight(),
    val coverageDiagnosis: CoverageDiagnosis = CoverageDiagnosis(),
    val budgetPace: BudgetPaceStatus = BudgetPaceStatus(),
    val sceneBreakdown: List<SpendSceneRow> = emptyList()
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class SmsFinanceViewModel @Inject constructor(
    private val financeRepo: SmsFinanceRepository,
    private val financeSyncScheduler: FinanceSyncScheduler,
    private val alarmRepo: AlarmRepository,
    sessionStore: SessionStore
) : ViewModel() {

    private val _isScanning = MutableStateFlow(false)
    private val _selectedCategory = MutableStateFlow<BillCategory?>(null)
    private val _analyticsScope = MutableStateFlow(AnalyticsScope.CREDIT_SPEND)
    private val _includeDebitTransfers = MutableStateFlow(false)
    private val _selectedMonth = MutableStateFlow<String?>(YearMonth.now().toString())
    private val _monthUserPicked = MutableStateFlow(false)
    private val _cardCycleSortMode = MutableStateFlow(CardCycleSortMode.SHORTEST_SINCE_STATEMENT)
    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
    private val _emailTestState = MutableStateFlow(EmailTestState())
    val emailTestState: StateFlow<EmailTestState> = _emailTestState.asStateFlow()

    private val _events = MutableSharedFlow<FinanceUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<FinanceUiEvent> = _events.asSharedFlow()

    private val currentYear: Int = LocalDate.now().year

    private val activeAlarmIdsFlow: StateFlow<Set<Long>> =
        sessionStore.userIdFlow
            .flatMapLatest { uid -> alarmRepo.observeAlarms(uid) }
            .map { list -> list.filter { it.enabled && it.status == 0 }.mapTo(hashSetOf()) { it.id } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val activeTxTypesFlow = combine(_analyticsScope, _includeDebitTransfers) { scope, includeTransfers ->
        scope.resolveTxTypes(includeTransfers)
    }

    private val monthlyTotalsFlow = activeTxTypesFlow.flatMapLatest { types ->
        financeRepo.observeMonthlyTotalsByTypes(types)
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

    private val bankSummariesFlow = combine(activeTxTypesFlow, effectiveMonthFlow) { types, month ->
        types to month
    }.flatMapLatest { (types, month) ->
        if (month == null) {
            financeRepo.observeBankTotalsAllByTypes(types)
        } else {
            financeRepo.observeBankTotalsForMonthByTypes(types, month)
        }
    }

    private val periodTransactionsFlow = combine(activeTxTypesFlow, effectiveMonthFlow) { types, month ->
        types to month
    }.flatMapLatest { (types, month) ->
        if (month == null) {
            financeRepo.observeAllTransactionsByTypes(types)
        } else {
            financeRepo.observeTransactionsForMonthByTypes(types, month)
        }
    }

    private val billsSnapshotFlow = combine(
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
        val dismissedList = filtered.filter { it.bill.isDismissed }
        val activeRows = filtered.filter { !it.bill.isDismissed }

        val actionableList = activeRows
            .filter { it.isActionable }
            .sortedWith(
                compareBy<BillRowUi>(
                    { it.bill.dueDate != null },
                    { it.bill.dueDate ?: LocalDate.MIN },
                    { -it.bill.smsDate }
                )
            )
        val historyList = activeRows
            .filter { !it.isActionable }
            .sortedWith(
                compareByDescending<BillRowUi> { it.bill.dueDate?.toEpochDay() ?: 0L }
                    .thenByDescending { it.bill.smsDate }
            )

        val subOverview = buildSubscriptionOverview(bills)
        BillsSnapshot(actionableList, historyList, dismissedList, selectedCat, subOverview)
    }

    private val feeProgressFlow = combine(
        financeRepo.observeCurrentYearBankSwipes(currentYear),
        financeRepo.observeBankFeeTargets()
    ) { yearSwipes, targets ->
        val swipesByBank = yearSwipes.associate { it.bankName to it.txCount }
        val allBanks = (swipesByBank.keys + targets.keys).distinct()
        allBanks.associateWith { bank ->
            BankFeeProgressUi(
                bankName = bank,
                year = currentYear,
                swipesThisYear = swipesByBank[bank] ?: 0,
                targetSwipes = targets[bank] ?: 0
            )
        }
    }

    private val metaAndConfigFlow = combine(
        _isScanning,
        financeRepo.scanMeta,
        financeRepo.observeEmailAccounts(),
        financeRepo.observeBlockedSources(),
        feeProgressFlow
    ) { scanning, meta, accounts, blocked, feeMap ->
        ConfigSnapshot(scanning, meta, accounts, blocked, feeMap)
    }

    private val scopeSelectionFlow = combine(_analyticsScope, _includeDebitTransfers) { scope, includeTransfers ->
        scope to includeTransfers
    }

    private val analyticsFlow = combine(
        scopeSelectionFlow,
        effectiveMonthFlow,
        monthlyTotalsFlow,
        bankSummariesFlow,
        periodTransactionsFlow
    ) { (scope, includeTransfers), effectiveMonth, monthly, banks, txs ->
        AnalyticsSnapshot(scope, includeTransfers, effectiveMonth, monthly, banks, txs)
    }

    private val cardCycleFlow = combine(
        financeRepo.observeAllBills(),
        financeRepo.observeCreditCardProfiles(),
        _cardCycleSortMode
    ) { bills, storedProfiles, sortMode ->
        val merged = CreditCardCycleCalculator.inferProfilesFromBills(
            bills = bills,
            existingProfiles = storedProfiles
        )
        val advices = CreditCardCycleCalculator.rankForToday(
            profiles = merged,
            today = LocalDate.now(),
            sortMode = sortMode
        )
        val hidden = merged.filter { it.hidden }
        CardCycleSnapshot(advices, hidden, sortMode)
    }

    private val deepAnalyticsInputFlow = combine(
        financeRepo.observeAllBills(),
        financeRepo.observeAllTransactions(SmsTxType.SPEND),
        financeRepo.observeAllTransactions(SmsTxType.BILL_SUMMARY),
        financeRepo.observeAllTransactionsByTypes(
            listOf(SmsTxType.SPEND, SmsTxType.DEBIT_SPEND, SmsTxType.DEBIT_TRANSFER)
        )
    ) { allBills, creditSpendTxs, allBillSummaryTxs, allCashSpendTxs ->
        DeepAnalyticsInputs(allBills, creditSpendTxs, allBillSummaryTxs, allCashSpendTxs)
    }

    val searchResult: StateFlow<FinanceSearchResult> = combine(
        _searchQuery,
        deepAnalyticsInputFlow
    ) { query, inputs ->
        FinanceAnalyticsEngine.searchFinanceRecords(
            query = query,
            allTransactions = inputs.allCashSpendTxs,
            allBills = inputs.allBills
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), FinanceSearchResult())

    val uiState: StateFlow<SmsFinanceUiState> = combine(
        metaAndConfigFlow,
        billsSnapshotFlow,
        analyticsFlow,
        cardCycleFlow,
        deepAnalyticsInputFlow
    ) { cfg, bills, analytics, cycles, deep ->
        val today = LocalDate.now()
        val recent12 = analytics.monthly.take(12)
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
        val total12mCents = recent12.sumOf { it.totalCents }
        val total12mTx = recent12.sumOf { it.txCount }
        val peak = recent12.maxByOrNull { it.totalCents }
        val annualInsight = AnnualSpendInsight(
            total12mCents = total12mCents,
            monthlyAvgCents = if (recent12.isNotEmpty()) total12mCents / recent12.size else 0L,
            activeMonthCount = recent12.size,
            peakMonth = peak?.txMonth,
            peakMonthCents = peak?.totalCents ?: 0L,
            totalTxCount12m = total12mTx,
            avgPerTxCents = if (total12mTx > 0) total12mCents / total12mTx else 0L
        )
        val cashflow = FinanceAnalyticsEngine.computeCashflowAndUnbilled(
            bills = deep.allBills,
            spendTxs = deep.allSpendTxs,
            cardAdvices = cycles.advices,
            today = today
        )
        val allIn = FinanceAnalyticsEngine.computeAllInBreakdown(
            bills = deep.allBills,
            selectedMonth = analytics.effectiveMonth,
            today = today
        )
        val distribution = FinanceAnalyticsEngine.computeSpendDistribution(analytics.txs)
        val coverage = FinanceAnalyticsEngine.computeCoverageDiagnosis(
            allSpendTxs = deep.allSpendTxs,
            allBillSummaryTxs = deep.allBillSummaryTxs,
            selectedMonth = analytics.effectiveMonth
        )
        val budgetReferenceSpent = if (analytics.scope == AnalyticsScope.CREDIT_SPEND && coverage.hasGap) {
            coverage.smartMergedTotalCents
        } else {
            totalCents
        }
        val budgetPace = FinanceAnalyticsEngine.computeBudgetPace(
            budgetCents = cfg.meta.monthlyBudgetCents,
            spentCents = budgetReferenceSpent,
            selectedMonth = analytics.effectiveMonth,
            today = today
        )
        val scenes = if (analytics.scope != AnalyticsScope.BILL_SUMMARY) {
            FinanceAnalyticsEngine.computeSceneBreakdown(analytics.txs)
        } else {
            emptyList()
        }

        SmsFinanceUiState(
            isScanning = cfg.isScanning,
            scanMeta = cfg.meta,
            emailAccounts = cfg.emailAccounts,
            blockedSources = cfg.blockedSources,
            actionableBills = bills.actionable,
            historyBills = bills.history,
            dismissedBills = bills.dismissed,
            selectedCategory = bills.selectedCategory,
            analyticsScope = analytics.scope,
            includeDebitTransfers = analytics.includeDebitTransfers,
            selectedMonth = analytics.effectiveMonth,
            availableMonths = months,
            monthlyTotals = recent12,
            bankSummaries = analytics.banks,
            periodTransactions = analytics.txs,
            periodTotalCents = totalCents,
            periodTxCount = totalCount,
            previousMonthTotalCents = prevMonthTotal,
            annualInsight = annualInsight,
            bankFeeProgressMap = cfg.feeMap,
            subscriptionOverview = bills.subscriptionOverview,
            cardCycleAdvices = cycles.advices,
            hiddenCardProfiles = cycles.hiddenProfiles,
            cardCycleSortMode = cycles.sortMode,
            cashflowForecast = cashflow,
            allInBreakdown = allIn,
            spendDistribution = distribution,
            coverageDiagnosis = coverage,
            budgetPace = budgetPace,
            sceneBreakdown = scenes
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SmsFinanceUiState())

    fun scanAll(monthsBack: Int = 12, fullEmailRescan: Boolean = false) {
        if (_isScanning.value) return
        viewModelScope.launch {
            _isScanning.value = true
            runCatching {
                financeRepo.scanAllSources(
                    monthsBack = monthsBack,
                    includeEmail = true,
                    fullEmailRescan = fullEmailRescan
                )
            }.onSuccess { result ->
                val parts = mutableListOf<String>()
                if (result.scannedSmsCount > 0) parts += "短信${result.scannedSmsCount}条"
                if (result.scannedEmailCount > 0) parts += "邮件${result.scannedEmailCount}封"
                if (result.autoReconciledPaidCount > 0) parts += "自动核销${result.autoReconciledPaidCount}笔"
                if (result.autoCreatedReminderCount > 0) parts += "自动建提醒${result.autoCreatedReminderCount}条"
                val detail = if (parts.isEmpty()) "扫描完成" else "已整理：${parts.joinToString(" · ")}"
                val errSuffix = result.emailErrors.firstOrNull()?.let { "（邮箱：$it）" }.orEmpty()
                _events.emit(FinanceUiEvent.Toast(detail + errSuffix))
            }.onFailure { err ->
                _events.emit(FinanceUiEvent.Toast("扫描失败：${err.message ?: "请检查权限与网络"}"))
            }
            _isScanning.value = false
        }
    }

    fun selectCategory(category: BillCategory?) {
        _selectedCategory.value = category
    }

    fun selectCardCycleSortMode(mode: CardCycleSortMode) {
        _cardCycleSortMode.value = mode
    }

    fun setSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setMonthlyBudgetCents(budgetCents: Long) {
        financeRepo.updateMonthlyBudgetCents(budgetCents)
        viewModelScope.launch {
            val msg = if (budgetCents <= 0L) {
                "已关闭月度预算参考线"
            } else {
                "已设置月度预算 ¥${budgetCents / 100}"
            }
            _events.emit(FinanceUiEvent.Toast(msg))
        }
    }

    fun saveCreditCardProfile(
        bankName: String,
        cardLast4: String?,
        statementDay: Int,
        dueDay: Int?
    ) {
        viewModelScope.launch {
            financeRepo.saveCreditCardProfile(
                bankName = bankName,
                cardLast4 = cardLast4,
                statementDay = statementDay,
                dueDay = dueDay,
                graceDays = null,
                hidden = false
            )
            _events.emit(FinanceUiEvent.Toast("已保存「$bankName」账单日（每月${statementDay}日）"))
        }
    }

    fun setCreditCardHidden(bankName: String, hidden: Boolean) {
        viewModelScope.launch {
            financeRepo.setCreditCardHidden(bankName, hidden)
            _events.emit(
                FinanceUiEvent.Toast(
                    if (hidden) "已隐藏「$bankName」，不再参与今日刷卡推荐"
                    else "已恢复显示「$bankName」"
                )
            )
        }
    }

    fun selectAnalyticsScope(scope: AnalyticsScope) {
        _analyticsScope.value = scope
        _monthUserPicked.value = false
    }

    fun setIncludeDebitTransfers(include: Boolean) {
        _includeDebitTransfers.value = include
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

    fun setBankFeeTarget(bankName: String, targetSwipes: Int) {
        viewModelScope.launch {
            financeRepo.setBankFeeTarget(bankName, targetSwipes)
            val msg = if (targetSwipes <= 0) {
                "已取消 $bankName 免年费追踪"
            } else {
                "已设置 $bankName 年度免年费目标：$targetSwipes 笔"
            }
            _events.emit(FinanceUiEvent.Toast(msg))
        }
    }

    fun createReminderForBill(bill: SmsBill) {
        viewModelScope.launch {
            runCatching {
                financeRepo.createReminderForBill(bill)
            }.onSuccess {
                val meta = uiState.value.scanMeta
                val timeStr = String.format(Locale.US, "%02d:%02d", meta.remindHour, meta.remindMinute)
                val hint = bill.dueDate?.minusDays(1)?.let { "${it.monthValue}月${it.dayOfMonth}日 $timeStr" } ?: "近期"
                _events.emit(FinanceUiEvent.Toast("已设提醒：${bill.institution}（$hint）"))
            }.onFailure {
                _events.emit(FinanceUiEvent.Toast("创建提醒失败，请重试"))
            }
        }
    }

    fun createRemindersForAllActionable() {
        val targets = uiState.value.actionableBills
            .filter { !it.hasActiveReminder }
            .map { it.bill }
        if (targets.isEmpty()) {
            viewModelScope.launch { _events.emit(FinanceUiEvent.Toast("所有待付款账单均已设置提醒")) }
            return
        }
        viewModelScope.launch {
            runCatching {
                financeRepo.createRemindersForBills(targets)
            }.onSuccess { res ->
                _events.emit(FinanceUiEvent.Toast("已批量生成 ${res.createdCount} 条到期前一天提醒"))
            }.onFailure {
                _events.emit(FinanceUiEvent.Toast("批量生成提醒失败，请重试"))
            }
        }
    }

    fun setBillPaid(bill: SmsBill, paid: Boolean) {
        viewModelScope.launch {
            runCatching {
                financeRepo.setBillPaid(bill, paid)
            }.onSuccess {
                _events.emit(
                    FinanceUiEvent.Toast(if (paid) "已标记已付并关闭关联提醒" else "已恢复为待付款")
                )
            }
        }
    }

    fun dismissBill(bill: SmsBill) {
        viewModelScope.launch {
            runCatching {
                financeRepo.dismissBill(bill)
            }.onSuccess {
                _events.emit(FinanceUiEvent.BillDismissed(bill))
            }
        }
    }

    fun restoreDismissedBill(bill: SmsBill) {
        viewModelScope.launch {
            financeRepo.restoreDismissedBill(bill)
            _events.emit(FinanceUiEvent.Toast("已恢复：${bill.displayTitle}"))
        }
    }

    fun blockInstitution(institution: String) {
        viewModelScope.launch {
            financeRepo.blockInstitution(institution)
            _events.emit(FinanceUiEvent.Toast("已屏蔽「$institution」，后续自动扫描不再提醒"))
        }
    }

    fun unblockInstitution(institution: String) {
        viewModelScope.launch {
            financeRepo.unblockInstitution(institution)
            _events.emit(FinanceUiEvent.Toast("已取消屏蔽「$institution」"))
        }
    }

    fun testEmailConnection(
        email: String,
        host: String,
        port: Int,
        authCode: String,
        provider: EmailProvider
    ) {
        if (email.isBlank() || authCode.isBlank() || host.isBlank()) {
            _emailTestState.value = EmailTestState(
                testing = false,
                message = "请填写完整邮箱地址、服务器和授权码",
                isSuccess = false
            )
            return
        }
        viewModelScope.launch {
            _emailTestState.value = EmailTestState(testing = true, message = "正在连接邮箱服务器...")
            val res = financeRepo.testEmailConnection(email, host, port, authCode, provider)
            res.onSuccess { count ->
                _emailTestState.value = EmailTestState(
                    testing = false,
                    message = "连接成功！收件箱共 $count 封邮件（只读模式）",
                    isSuccess = true
                )
            }.onFailure { err ->
                _emailTestState.value = EmailTestState(
                    testing = false,
                    message = "连接失败：${err.message ?: "请检查授权码与 IMAP 开关"}",
                    isSuccess = false
                )
            }
        }
    }

    fun clearEmailTestState() {
        _emailTestState.value = EmailTestState()
    }

    fun saveEmailAndSync(
        email: String,
        provider: EmailProvider,
        host: String,
        port: Int,
        authCode: String,
        onSaved: () -> Unit
    ) {
        if (email.isBlank() || authCode.isBlank() || host.isBlank()) {
            _emailTestState.value = EmailTestState(
                testing = false,
                message = "请填写完整邮箱地址、服务器和授权码",
                isSuccess = false
            )
            return
        }
        viewModelScope.launch {
            _emailTestState.value = EmailTestState(testing = true, message = "正在验证并加密保存...")
            val testRes = financeRepo.testEmailConnection(email, host, port, authCode, provider)
            testRes.onSuccess {
                financeRepo.saveEmailAccount(email, provider, host, port, authCode)
                financeSyncScheduler.ensureScheduled(replaceExisting = false)
                _emailTestState.value = EmailTestState()
                onSaved()
                scanAll(monthsBack = 12, fullEmailRescan = false)
            }.onFailure { err ->
                _emailTestState.value = EmailTestState(
                    testing = false,
                    message = "验证失败，未保存：${err.message ?: "请检查授权码"}",
                    isSuccess = false
                )
            }
        }
    }

    fun deleteEmailAccount(id: Long) {
        viewModelScope.launch {
            financeRepo.deleteEmailAccount(id)
            _events.emit(FinanceUiEvent.Toast("已移除邮箱账号"))
        }
    }

    fun updateSyncSettings(
        dailySyncEnabled: Boolean,
        dailySyncHour: Int,
        dailySyncMinute: Int,
        autoCreateReminders: Boolean,
        remindHour: Int,
        remindMinute: Int
    ) {
        financeRepo.updateSyncSettings(
            dailySyncEnabled = dailySyncEnabled,
            dailySyncHour = dailySyncHour,
            dailySyncMinute = dailySyncMinute,
            autoCreateReminders = autoCreateReminders,
            remindHour = remindHour,
            remindMinute = remindMinute
        )
        financeSyncScheduler.ensureScheduled(replaceExisting = true)
        viewModelScope.launch {
            val syncTime = String.format(Locale.US, "%02d:%02d", dailySyncHour, dailySyncMinute)
            val remTime = String.format(Locale.US, "%02d:%02d", remindHour, remindMinute)
            _events.emit(
                FinanceUiEvent.Toast(
                    if (dailySyncEnabled) "已保存：每日 $syncTime 自动整理 · 提前1天 $remTime 提醒"
                    else "已保存设置（每日自动整理已暂停）"
                )
            )
        }
    }

    private fun buildSubscriptionOverview(allBills: List<SmsBill>): SubscriptionCostOverview {
        val subBills = allBills
            .filter {
                !it.isDismissed &&
                    (it.category == BillCategory.MEMBERSHIP || it.category == BillCategory.DOMAIN_CLOUD)
            }
            .sortedByDescending { it.smsDate }
            .distinctBy { "${it.institution}|${it.itemTitle.orEmpty()}" }

        val items = subBills.map { bill ->
            val approxCny = approximateCnyCents(bill.amountCents, bill.currency)
            // Monthly memberships typically renew monthly unless domain/annual; estimate annual cleanly
            val isLikelyMonthly = bill.category == BillCategory.MEMBERSHIP &&
                (bill.rawSnippet.contains("month", ignoreCase = true) ||
                    bill.rawSnippet.contains("月") ||
                    bill.rawSnippet.contains("Plus", ignoreCase = true) ||
                    bill.rawSnippet.contains("Pro", ignoreCase = true)) &&
                !bill.rawSnippet.contains("year", ignoreCase = true) &&
                !bill.rawSnippet.contains("annual", ignoreCase = true) &&
                !bill.rawSnippet.contains("年")
            val annualCny = if (isLikelyMonthly) approxCny * 12L else approxCny
            SubscriptionItemUi(bill = bill, approxAnnualCnyCents = annualCny)
        }
        val annualTotal = items.sumOf { it.approxAnnualCnyCents }
        return SubscriptionCostOverview(
            items = items,
            approxAnnualTotalCnyCents = annualTotal,
            approxMonthlyTotalCnyCents = annualTotal / 12L
        )
    }

    private fun isActionable(bill: SmsBill, today: LocalDate, zone: ZoneId): Boolean {
        if (bill.isPaid || bill.isDismissed) return false
        val due = bill.dueDate
        if (due != null) {
            return !due.isBefore(today.minusDays(14))
        }
        val smsDate = Instant.ofEpochMilli(bill.smsDate).atZone(zone).toLocalDate()
        return !smsDate.isBefore(today.minusDays(30))
    }

    private data class ConfigSnapshot(
        val isScanning: Boolean,
        val meta: SmsScanMeta,
        val emailAccounts: List<EmailAccount>,
        val blockedSources: List<String>,
        val feeMap: Map<String, BankFeeProgressUi>
    )

    private data class BillsSnapshot(
        val actionable: List<BillRowUi>,
        val history: List<BillRowUi>,
        val dismissed: List<BillRowUi>,
        val selectedCategory: BillCategory?,
        val subscriptionOverview: SubscriptionCostOverview
    )

    private data class AnalyticsSnapshot(
        val scope: AnalyticsScope,
        val includeDebitTransfers: Boolean,
        val effectiveMonth: String?,
        val monthly: List<MonthlySpendSummary>,
        val banks: List<BankSpendSummary>,
        val txs: List<SmsTransaction>
    )

    private data class CardCycleSnapshot(
        val advices: List<CreditCardCycleAdvice>,
        val hiddenProfiles: List<CreditCardProfile>,
        val sortMode: CardCycleSortMode
    )

    private data class DeepAnalyticsInputs(
        val allBills: List<SmsBill>,
        val allSpendTxs: List<SmsTransaction>,
        val allBillSummaryTxs: List<SmsTransaction>,
        val allCashSpendTxs: List<SmsTransaction>
    )
}
