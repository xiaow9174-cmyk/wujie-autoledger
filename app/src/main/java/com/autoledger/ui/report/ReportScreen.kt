package com.autoledger.ui.report

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.autoledger.ui.common.ReferenceCard
import com.autoledger.ui.common.LedgerMoney
import com.autoledger.ui.common.SegmentedControl
import com.autoledger.ui.common.CategoryBadge
import com.autoledger.ui.common.CategoryOptionBadge
import com.autoledger.ui.common.categoryTint
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerMuted
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.data.local.TransactionEntity
import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.repository.CustomCategoryRepository
import com.autoledger.data.repository.TransactionRepository
import com.autoledger.ui.common.MonthSummaryCard
import com.autoledger.util.MoneyFormat
import java.math.BigDecimal
import java.time.YearMonth
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn

/** 报表页顶部模式：月账单看单月明细结构，年账单看全年逐月。 */
enum class ReportMode(val label: String) {
    MONTH("月账单"),
    YEAR("年账单"),
}

@OptIn(ExperimentalCoroutinesApi::class)
/**
 * 账单页。与统计页一样多接一个自分类仓库：分组键必须是解析后的分类，
 * 否则自定义分类的账单会被算进兜底的「其他」。
 */
class ReportViewModel(
    private val repository: TransactionRepository,
    customRepo: CustomCategoryRepository,
) : ViewModel() {

    /**
     * 自分类：报告分组与 Top5 展示共用同一份。
     * 分成两次各读一次会让「图上的分类」和「下面那行字的分类」在分类刚改完的一瞬间对不上。
     */
    val customs: StateFlow<List<CustomCategoryEntity>> = customRepo.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    private val mode = MutableStateFlow(ReportMode.MONTH)
    private val selectedMonth = MutableStateFlow(YearMonth.now())
    private val selectedYear = MutableStateFlow(YearMonth.now().year)

    val currentMode: StateFlow<ReportMode> = mode.asStateFlow()
    val month: StateFlow<YearMonth> = selectedMonth.asStateFlow()
    val year: StateFlow<Int> = selectedYear.asStateFlow()

    /** 当前展示的月账单。范围查询只取当月与上月，不读无关历史。 */
    val monthReport: StateFlow<MonthReport?> = combine(selectedMonth, customs) { current, custom -> current to custom }
        .flatMapLatest { (current, custom) ->
            flow {
                val start = MonthTotals.startOfMonth(current)
                val end = MonthTotals.endOfMonth(current)
                val prev = current.minusMonths(1)
                val prevStart = MonthTotals.startOfMonth(prev)
                val prevEnd = MonthTotals.endOfMonth(prev)
                val rows = repository.listInRange(start, end)
                val prevExpense = MonthTotals.of(repository.listInRange(prevStart, prevEnd)).expense
                emit(MonthReport.of(current, rows, prevExpense, customCategories = custom))
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    /** 当前展示的年账单，12 个月桶。 */
    val yearReport: StateFlow<YearReport?> = selectedYear.flatMapLatest { current ->
        flow {
            val rows = repository.listInRange(YearReport.startOfYear(current), YearReport.endOfYear(current))
            emit(YearReport.of(rows, current))
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), null)

    fun setMode(value: ReportMode) {
        mode.value = value
    }

    fun shiftMonth(delta: Long) {
        selectedMonth.value = selectedMonth.value.plusMonths(delta)
        selectedYear.value = selectedMonth.value.year
    }

    fun shiftYear(delta: Int) {
        selectedYear.value += delta
    }

    /** 年账单里点某个月 → 切到那个月的月账单。 */
    fun openMonth(target: YearMonth) {
        selectedMonth.value = target
        selectedYear.value = target.year
        mode.value = ReportMode.MONTH
    }

    companion object {
        private const val STOP_TIMEOUT = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                ReportViewModel(app.transactionRepository, app.customCategoryRepository)
            }
        }
    }
}

@Composable
fun ReportScreen(viewModel: ReportViewModel = viewModel(factory = ReportViewModel.Factory)) {
    val mode by viewModel.currentMode.collectAsStateWithLifecycle()
    val month by viewModel.month.collectAsStateWithLifecycle()
    val year by viewModel.year.collectAsStateWithLifecycle()
    val monthReport by viewModel.monthReport.collectAsStateWithLifecycle()
    val customCategories by viewModel.customs.collectAsStateWithLifecycle()
    val yearReport by viewModel.yearReport.collectAsStateWithLifecycle()
    var showAllCategories by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(com.autoledger.ui.theme.LedgerCanvas),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 20.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        item(key = "header") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("账单", style = MaterialTheme.typography.headlineSmall, color = LedgerInk)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { if (mode == ReportMode.MONTH) viewModel.shiftMonth(-1) else viewModel.shiftYear(-1) }, modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "上一个")
                    }
                    Text(
                        text = if (mode == ReportMode.MONTH) "${month.year}年${month.monthValue}月" else "${year}年",
                        style = MaterialTheme.typography.titleSmall,
                        color = LedgerInk,
                    )
                    IconButton(
                        onClick = { if (mode == ReportMode.MONTH) viewModel.shiftMonth(1) else viewModel.shiftYear(1) }, modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "下一个")
                    }
                    }
                }
                SegmentedControl(
                    labels = ReportMode.entries.map { it.label },
                    selectedIndex = mode.ordinal,
                    onSelect = { index -> viewModel.setMode(ReportMode.entries[index]) },
                )
            }
        }

        if (mode == ReportMode.MONTH) {
            monthReport?.let { report ->
                item(key = "month-summary") { MonthSummaryCard(report.totals) }
                item(key = "month-compare") {
                    val change = report.expenseChange
                    if (change.signum() != 0) {
                        val direction = if (change.signum() > 0) "多" else "少"
                        Text(
                            text = "支出较上月${direction} ${MoneyFormat.display(change.abs())}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                if (report.categories.isNotEmpty()) {
                    item(key = "categories-card") {
                        ReferenceCard(radius = 20.dp) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("本月分类统计", style = MaterialTheme.typography.titleSmall, color = LedgerInk, modifier = Modifier.weight(1f))
                                Text(
                                    if (showAllCategories) "收起  ‹" else "查看全部  ›",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = LedgerGreen,
                                    modifier = Modifier.clickable { showAllCategories = !showAllCategories },
                                )
                            }
                            report.categories.take(if (showAllCategories) report.categories.size else 5)
                                .forEach { slice -> CategorySliceRow(slice, report.totals.expense) }
                        }
                    }
                }
                if (report.top.isNotEmpty()) {
                    item(key = "top-card") {
                        ReferenceCard(radius = 20.dp) {
                            Text("支出排行", style = MaterialTheme.typography.titleSmall, color = LedgerInk, modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 4.dp))
                            report.top.take(5).forEachIndexed { index, row ->
                                TopRow(index + 1, row, CategoryOption.customIndex(customCategories))
                            }
                        }
                    }
                }
                if (report.daily.size >= 2) {
                    item(key = "trend-title") { SectionTitle("按日趋势") }
                    item(key = "trend") { com.autoledger.ui.common.DailyTrendChart(report.daily) }
                }
            }
        } else {
            yearReport?.let { report ->
                item(key = "year-summary") { MonthSummaryCard(report.toMonthTotals()) }
                item(key = "year-title") { SectionTitle("逐月") }
                report.months.forEachIndexed { index, totals ->
                    val target = YearMonth.of(report.year, index + 1)
                    item(key = "year-month-$index") {
                        YearMonthRow(index + 1, totals, onClick = { viewModel.openMonth(target) })
                    }
                }
            }
        }
    }
}

private fun YearReport.toMonthTotals() = MonthTotals(income, expense, refund, BigDecimal.ZERO, months.sumOf { it.count })

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun CategorySliceRow(slice: CategorySlice, totalExpense: BigDecimal) {
    val tint = categoryTint(slice.option)
    val fraction = if (totalExpense.signum() == 0) 0f else slice.amount.divide(totalExpense, 4, java.math.RoundingMode.HALF_UP).toFloat().coerceIn(0f, 1f)
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        CategoryOptionBadge(slice.option, size = 36.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(slice.option?.name ?: "未分类", style = MaterialTheme.typography.bodyMedium, color = LedgerInk, modifier = Modifier.weight(1f))
                Text(LedgerMoney.display(slice.amount), style = MaterialTheme.typography.bodyMedium, color = LedgerInk, fontWeight = FontWeight.SemiBold)
            }
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(4.dp), color = tint, trackColor = tint.copy(alpha = .12f))
        }
    }
}

@Composable
private fun TopRow(rank: Int, row: TransactionEntity, customs: Map<Long, CategoryOption.Custom>) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(Modifier.size(25.dp).background(if (rank == 1) Color(0xFFFFF0E3) else Color(0xFFF3F5F3), CircleShape), contentAlignment = Alignment.Center) {
            Text(rank.toString(), style = MaterialTheme.typography.labelMedium, color = if (rank == 1) Color(0xFFE7A04E) else LedgerMuted)
        }
        Text(
            text = row.merchant ?: row.note ?: CategoryOption.forTransaction(row, customs)?.name ?: "未分类",
            style = MaterialTheme.typography.bodyMedium,
            color = LedgerInk,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(LedgerMoney.display(row.amount), style = MaterialTheme.typography.bodyMedium, color = LedgerInk, fontWeight = FontWeight.SemiBold)
    }
}

/** 年账单里的一行：月份 | 收入 | 支出 | 结余，点击进入该月月账单。 */
@Composable
private fun YearMonthRow(monthNumber: Int, totals: MonthTotals, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${monthNumber}月", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(0.6f))
        Text(MoneyFormat.display(totals.income), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
        Text(MoneyFormat.display(totals.expense), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(MoneyFormat.display(totals.balance), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.tertiary, modifier = Modifier.weight(1f))
    }
}
