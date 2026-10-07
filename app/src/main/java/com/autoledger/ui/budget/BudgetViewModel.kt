package com.autoledger.ui.budget

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.budget.BudgetRepository
import com.autoledger.data.local.BudgetAlertRuleEntity
import com.autoledger.data.local.BudgetRepeatPolicy
import com.autoledger.data.local.BudgetThresholdType
import com.autoledger.settings.AppSettingsRepository
import java.math.BigDecimal
import java.time.YearMonth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class BudgetViewModel(
    private val budgetRepository: BudgetRepository,
    private val settingsRepository: AppSettingsRepository,
) : ViewModel() {

    /** 预算页编辑的是本月与默认值；月/年浏览在账单页。 */
    private val month = YearMonth.now()

    val error = MutableStateFlow<String?>(null)

    val rules = budgetRepository.observeRules()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    /** 本月生效预算（覆盖行或默认）。 */
    val monthBudget: StateFlow<BigDecimal> = budgetRepository.observeMonthBudget(month)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), BigDecimal("2000.00"))

    /** 本月是否覆盖了默认预算。 */
    val monthOverridden: StateFlow<Boolean> = budgetRepository.observeMonthBudgetOverride(month)
        .map { it != null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), false)

    val defaultBudget: StateFlow<String> = settingsRepository.settings
        .map { it.monthlyBudgetDefault }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), "2000.00")

    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            try { block(); error.value = null }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (e: Exception) { error.value = e.message ?: "保存失败，请重试" }
        }
    }

    fun setMonthBudget(amountText: String) = change { budgetRepository.setMonthBudget(month, amountText) }

    fun useDefaultBudget() = change { budgetRepository.clearMonthBudget(month) }

    fun setDefaultBudget(amountText: String) = change { budgetRepository.setDefaultBudget(amountText) }

    fun setRuleEnabled(id: Long, enabled: Boolean) = change { budgetRepository.setRuleEnabled(id, enabled) }

    fun deleteRule(id: Long) = change { budgetRepository.deleteRule(id) }

    /**
     * 保存规则。百分比与日期的数值校验在这里做（UI 传文本），金额走仓库的 BigDecimal 校验。
     */
    fun saveRule(
        id: Long,
        name: String,
        type: BudgetThresholdType,
        percentText: String,
        amountText: String,
        dayLimitText: String,
        message: String,
    ) = change {
        val trimmedName = name.trim()
        require(trimmedName.isNotEmpty()) { "规则名称不能为空" }
        val trimmedMessage = message.trim()
        require(trimmedMessage.isNotEmpty()) { "提醒文案不能为空" }
        val dayLimit = dayLimitText.trim().toIntOrNull()
        require(dayLimit == null || dayLimit in 1..31) { "日期上限应为 1–31，留空表示不限" }
        val existing = rules.value.firstOrNull { it.id == id }
        val rule = BudgetAlertRuleEntity(
            id = id,
            name = trimmedName,
            enabled = existing?.enabled ?: true,
            thresholdType = type,
            thresholdPercent = if (type == BudgetThresholdType.PERCENT) {
                val percent = percentText.trim().toIntOrNull()
                require(percent != null && percent in 1..100) { "比例阈值应为 1–100 的整数" }
                percent
            } else {
                null
            },
            thresholdAmount = if (type == BudgetThresholdType.ABSOLUTE) {
                BudgetRepository.parseAmount(amountText)
            } else {
                null
            },
            dayLimit = dayLimit,
            messageTemplate = trimmedMessage,
            repeatPolicy = existing?.repeatPolicy ?: BudgetRepeatPolicy.ONCE_PER_MONTH,
            createdAt = existing?.createdAt ?: System.currentTimeMillis(),
        )
        budgetRepository.updateRule(rule)
    }

    companion object {
        private const val STOP_TIMEOUT = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                BudgetViewModel(app.budgetRepository, app.settingsRepository)
            }
        }
    }
}
