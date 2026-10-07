package com.autoledger.ui.learning

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.classify.CategoryLearningRepository
import com.autoledger.classify.CategoryLearningPolicy
import com.autoledger.classify.MerchantCategoryPreference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 分类学习管理页的状态。
 *
 * 页面只读 [CategoryLearningRepository]，**不解析文本、不改账单**：
 * 用户在这里能做的只有「忘掉某个交易对方」和「清空学习记录」，
 * 而这两件事都不会碰到他的账。
 */
class CategoryLearningViewModel(
    private val repository: CategoryLearningRepository,
) : ViewModel() {

    private val _preferences = MutableStateFlow<List<MerchantCategoryPreference>>(emptyList())
    val preferences = _preferences.asStateFlow()

    private val _loading = MutableStateFlow(true)
    val loading = _loading.asStateFlow()

    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()

    init { refresh() }

    fun refresh() = viewModelScope.launch {
        _loading.value = true
        _preferences.value = withContext(Dispatchers.IO) { repository.preferences() }
        _loading.value = false
    }

    /**
     * 忘掉一个交易对方。**只删学习证据**——用户想纠正的是「以后别自作主张」，
     * 不是「把我过去的账改掉」。
     */
    fun forget(merchantNormalized: String) = viewModelScope.launch {
        val removed = withContext(Dispatchers.IO) { repository.forgetMerchant(merchantNormalized) }
        _message.value = "已忘记「$merchantNormalized」，删除 $removed 条学习记录；账单未改动"
        refresh()
    }

    /** 清空学习记录。用 DELETE 而不是 clearAllTables：账单、规则、预算一条都不能碰。 */
    fun clearAll() = viewModelScope.launch {
        val removed = withContext(Dispatchers.IO) { repository.clearAll() }
        _message.value = "已清除 $removed 条学习记录；账单、规则与预算均未改动"
        refresh()
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                CategoryLearningViewModel(app.categoryLearningRepository)
            }
        }
    }
}

/** 给用户看的档位文案。**不显示置信度小数**——0.8333 对普通用户没有意义。 */
fun CategoryLearningPolicy.Level.label(): String = when (this) {
    CategoryLearningPolicy.Level.HIGH -> "高可信"
    CategoryLearningPolicy.Level.MEDIUM -> "学习中"
    CategoryLearningPolicy.Level.CONFLICT -> "存在冲突"
    CategoryLearningPolicy.Level.LEARNING -> "继续学习中"
}
