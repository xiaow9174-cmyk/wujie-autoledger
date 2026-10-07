package com.autoledger.ui.stats

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.data.model.TransactionType
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.repository.CustomCategoryRepository
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.ui.report.CategorySlice
import com.autoledger.ui.report.DailyAmount
import com.autoledger.ui.report.MonthTotals
import com.autoledger.ui.report.dailyTotals
import com.autoledger.ui.report.inRange
import com.autoledger.ui.report.totalAmount
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

/**
 * 统计页：偏「分析」——收入/支出切换、分类占比与笔数、每日趋势、分类确认状态分布。
 * 月/年总览报告在「账单」页，两边不重复造。
 */
/**
 * 统计。多接一个自分类仓库：分组键是**解析后的分类**，不然自定义分类的账单
 * 会全部并进兜底的「其他」，图表直接失真。
 */
class StatsViewModel(
    private val repository: TransactionRepository,
    private val customCategories: CustomCategoryRepository,
) : ViewModel() {

    private val selectedMonth = MutableStateFlow(YearMonth.now())
    private val direction = MutableStateFlow(TransactionType.EXPENSE)

    val month = selectedMonth.asStateFlow()
    val currentDirection: StateFlow<TransactionType> = direction.asStateFlow()

    val summary = combine(repository.observeAll(), selectedMonth, direction) { rows, month, type ->
        StatsSummary.of(rows, month, type = type)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatsSummary.of(emptyList(), selectedMonth.value))

    /** 当前月指定类型的分类切片（含未分类），按金额降序。 */
    val slices = combine(repository.observeAll(), customCategories.observe(), selectedMonth, direction) { rows, customs, month, type ->
        val index = CategoryOption.customIndex(customs)
        rows.inRange(MonthTotals.startOfMonth(month), MonthTotals.endOfMonth(month))
            .filter { it.transactionType == type }
            .groupBy { CategoryOption.forTransaction(it, index) }
            .map { (option, list) -> CategorySlice(option, list.totalAmount(), list.size) }
            .sortedByDescending { it.amount }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** 当前月指定类型的按日趋势。 */
    val daily = combine(repository.observeAll(), selectedMonth, direction) { rows, month, type ->
        dailyTotals(rows.inRange(MonthTotals.startOfMonth(month), MonthTotals.endOfMonth(month)), type)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    fun shiftMonth(delta: Long) { selectedMonth.value = selectedMonth.value.plusMonths(delta) }
    fun currentMonth() { selectedMonth.value = YearMonth.now() }
    fun setDirection(type: TransactionType) { direction.value = type }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                StatsViewModel(app.transactionRepository, app.customCategoryRepository)
            }
        }
    }
}
