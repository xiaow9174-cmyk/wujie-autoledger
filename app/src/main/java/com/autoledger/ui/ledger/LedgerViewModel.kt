package com.autoledger.ui.ledger

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.budget.BudgetRepository
import com.autoledger.data.local.CategoryRuleEntity
import com.autoledger.data.local.PendingTransactionEntity
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.RuleDirection
import com.autoledger.data.model.TransactionType
import com.autoledger.data.repository.PendingConfirmOutcome
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.settings.AppSettings
import com.autoledger.settings.AppSettingsRepository
import com.autoledger.ui.pending.PendingRecheck
import com.autoledger.ui.pending.PendingRecheckItem
import com.autoledger.ui.report.MonthTotals
import com.autoledger.ui.report.inRange
import java.time.YearMonth
import java.math.BigDecimal
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 「要不要以后自动归类类似交易？」这一问的载荷。
 *
 * 只是把用户刚做出的选择打包，**不是已创建的规则**——点「创建规则」进编辑页确认后才落库。
 */
data class AutoRuleOffer(
    val field: MatchField,
    val value: String,
    val category: Category,
    val direction: RuleDirection,
)

fun AutoRuleOffer.toPrefill() = com.autoledger.ui.autocategory.AutoRulePrefill(field, value, category, direction)

/**
 * 该不该弹「以后自动归类类似交易吗？」，以及弹的时候问什么。
 *
 * 抽成顶层纯函数是因为这条提示**触发条件很挑**：三个条件必须同时成立——这笔原本是
 * 未分类、是自动记账来的、且拿得出来源或商户。写在 ViewModel 里就只能靠真机手工验证，
 * 改一次没人敢确定没改坏；抽出来就能被单测锁住。
 *
 * 优先用商户：它是用户看得见、可校验的身份。没有商户才退回来源包名——这时值会是
 * `com.tencent.mm` 这种宽键，提示里原样显示，由用户判断要不要建。
 *
 * 返回 null 表示「不弹」，非 null 也**只表示值得弹**，不表示已经建了规则。
 */
fun buildAutoRuleOffer(row: TransactionEntity?, category: Category): AutoRuleOffer? {
    if (row == null || row.category != null) return null
    if (row.sourcePackage == TransactionRepository.MANUAL_SOURCE) return null

    val merchant = row.merchant?.trim().orEmpty()
    val direction = when (row.transactionType) {
        TransactionType.EXPENSE -> RuleDirection.EXPENSE
        TransactionType.INCOME -> RuleDirection.INCOME
        else -> RuleDirection.ANY
    }
    return if (merchant.isNotEmpty()) {
        AutoRuleOffer(MatchField.MERCHANT, merchant, category, direction)
    } else {
        AutoRuleOffer(MatchField.SOURCE, row.sourcePackage, category, direction)
    }
}

/** 明细列表的筛选。 */
enum class LedgerFilter(val label: String) {
    ALL("全部"),

    /** 需要用户处理的：还没分类的，以及系统给了推测但用户没确认的。 */
    NEEDS_ATTENTION("待处理");

    fun matches(row: TransactionEntity): Boolean = when (this) {
        ALL -> true
        NEEDS_ATTENTION -> row.category == null || !row.confirmedByUser
    }
}

class LedgerViewModel(
    private val transactionRepository: TransactionRepository,
    private val settingsRepository: AppSettingsRepository,
    private val budgetRepository: BudgetRepository,
) : ViewModel() {

    private val filter = MutableStateFlow(LedgerFilter.ALL)
    private val selectedMonth = MutableStateFlow(YearMonth.now())

    /** 明细页当前展示的月份。默认本月，可前后翻。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val month: StateFlow<YearMonth> = selectedMonth.asStateFlow()

    val error = MutableStateFlow<String?>(null)

    /**
     * 「以后自动归类类似交易吗？」的提议。**null = 不弹**。
     * 界面消费后调用 [dismissRuleOffer]，否则同一笔会反复弹。
     */
    val autoRuleOffer = MutableStateFlow<AutoRuleOffer?>(null)

    val rules = transactionRepository.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    val settings = settingsRepository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), AppSettings.defaults)

    fun shiftMonth(delta: Long) {
        selectedMonth.value = selectedMonth.value.plusMonths(delta)
    }

    fun backToCurrentMonth() {
        selectedMonth.value = YearMonth.now()
    }

    /** 当前月的生效预算（覆盖行或默认值），给预算进度条用。 */
    @OptIn(ExperimentalCoroutinesApi::class)
    val budget: StateFlow<BigDecimal> = selectedMonth
        .flatMapLatest { budgetRepository.observeMonthBudget(it) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), BigDecimal("2000.00"))

    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block(); error.value = null }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error.value = e.message ?: "保存失败，请重试" }
        }
    }

    /** 待确认项。它们**不在账单表里，也不进任何汇总**，直到用户确认。 */
    val pending: StateFlow<List<PendingTransactionEntity>> = transactionRepository.observePending()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    val pendingCount: StateFlow<Int> = transactionRepository.observePendingCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), 0)

    /**
     * 「重新识别」的判定结果。**只在内存里算，不回写待确认行**——
     * 行上的 reason / 金额是历史与用户手工填写，识别建议在用户按下确认前不产生任何副作用。
     */
    private val recheckResultsState = MutableStateFlow<List<PendingRecheckItem>>(emptyList())
    val recheckResults: StateFlow<List<PendingRecheckItem>> = recheckResultsState.asStateFlow()

    /** 重新识别之后的一次性提示（例如「该笔已在账单中」）。null = 没有要提示的。 */
    private val recheckNoticeState = MutableStateFlow<String?>(null)
    val recheckNotice: StateFlow<String?> = recheckNoticeState.asStateFlow()

    /**
     * 用当前解析器把每条待确认重判一遍。**只读**：重复调用不会产生新数据，
     * 结果只是给用户看的建议，入账与忽略仍要他逐条手动确认。
     */
    fun recheckPending() = change {
        recheckNoticeState.value = null
        recheckResultsState.value = PendingRecheck.compute(pending.value)
    }

    /**
     * 按识别结果确认入账。入账前先查同源同额同时间窗的正式账单（见
     * [TransactionRepository.confirmPendingIfNew]），已有就不重复入账并把原因交回界面提示。
     */
    fun confirmRecheckedPending(id: Long, amount: String, type: TransactionType, merchant: String) = change {
        recheckNoticeState.value = when (
            transactionRepository.confirmPendingIfNew(id, amount, type, merchant)
        ) {
            PendingConfirmOutcome.BOOKED -> null
            PendingConfirmOutcome.ALREADY_IN_LEDGER -> "该笔已在账单中，未重复入账"
            PendingConfirmOutcome.NOT_FOUND -> "这条待确认已经不在了，未做任何改动"
        }
    }

    fun confirmPending(id: Long, amount: String, type: TransactionType, merchant: String) = change {
        recheckNoticeState.value = null
        transactionRepository.confirmPending(id, amount, type, merchant)
    }

    fun ignorePending(id: Long) = change {
        recheckNoticeState.value = null
        transactionRepository.ignorePending(id)
    }

    fun deleteRule(rule: CategoryRuleEntity) = change {
        transactionRepository.deleteRule(rule)
    }

    fun editDetails(id: Long, amount: String, merchant: String) = change {
        transactionRepository.editDetails(id, amount, merchant)
    }

    fun delete(id: Long) = change { transactionRepository.delete(id) }

    private val allTransactions: StateFlow<List<TransactionEntity>> =
        transactionRepository.observeAll()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    val currentFilter: StateFlow<LedgerFilter> = filter.asStateFlow()

    /** 当前月 + 筛选后的账单，按时间倒序。 */
    val visibleTransactions: StateFlow<List<TransactionEntity>> =
        combine(allTransactions, filter, selectedMonth) { rows, current, month ->
            val start = MonthTotals.startOfMonth(month)
            val end = MonthTotals.endOfMonth(month)
            rows.inRange(start, end).filter(current::matches)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    /** 当前月的收支合计。始终基于全部交易，不受筛选影响——筛选只是看账的方式，不是改账。 */
    val monthTotals: StateFlow<MonthTotals> = combine(allTransactions, selectedMonth) { rows, month ->
        MonthTotals.of(rows.inRange(MonthTotals.startOfMonth(month), MonthTotals.endOfMonth(month)))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), MonthTotals.EMPTY)

    val needsAttentionCount: StateFlow<Int> = combine(allTransactions, selectedMonth) { rows, month ->
        val start = MonthTotals.startOfMonth(month)
        val end = MonthTotals.endOfMonth(month)
        rows.inRange(start, end).count(LedgerFilter.NEEDS_ATTENTION::matches)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), 0)

    fun setFilter(value: LedgerFilter) {
        filter.value = value
    }

    fun setCategory(id: Long, category: Category, learn: Boolean, customCategoryId: Long? = null) {
        change {
            // 改之前的那笔必须先读出来：提示要判断「原本是不是未分类」，
            // 而 setCategory 之后 category 已经是新值，读不到旧状态了。
            val before = transactionRepository.find(id)
            transactionRepository.setCategory(id, category, learn, customCategoryId)
            // 自定义分类不提示建规则：自动归类规则的目标分类只能是内置分类（§17），
            // 此时给出「以后同条件的账都归成其他」的建议只会教出一条错规则。
            autoRuleOffer.value = if (customCategoryId == null) buildAutoRuleOffer(before, category) else null
        }
    }

    fun dismissRuleOffer() {
        autoRuleOffer.value = null
    }

    fun confirmCategory(id: Long) {
        change { transactionRepository.confirmCategory(id) }
    }

    fun clearCategory(id: Long) {
        change { transactionRepository.clearCategory(id) }
    }

    companion object {
        private const val STOP_TIMEOUT = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                LedgerViewModel(app.transactionRepository, app.settingsRepository, app.budgetRepository)
            }
        }
    }
}
