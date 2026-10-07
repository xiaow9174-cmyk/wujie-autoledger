package com.autoledger.ui.autocategory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.data.local.AutoCategoryRuleDao
import com.autoledger.data.local.AutoCategoryRuleEntity
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * 自动归类规则页的 ViewModel。
 *
 * 只做四件事：列出、保存、删除、切换启用。**所有写操作都落本地表**，
 * 没有任何网络调用——规则里含商户与关键词，这些不该离开本机。
 */
class AutoCategoryRulesViewModel(
    private val dao: AutoCategoryRuleDao,
) : ViewModel() {

    val rules: StateFlow<List<AutoCategoryRuleEntity>> = dao.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())

    var error: kotlinx.coroutines.flow.MutableStateFlow<String?> =
        kotlinx.coroutines.flow.MutableStateFlow(null)
        private set

    private fun change(block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
                error.value = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = e.message ?: "保存失败，请重试"
            }
        }
    }

    /** 编辑页按 id 取规则；id = 0 表示新建。 */
    suspend fun load(id: Long): AutoCategoryRuleEntity? =
        if (id <= 0L) null else dao.findById(id)

    fun save(rule: AutoCategoryRuleEntity) = change { dao.upsert(rule) }

    fun delete(id: Long) = change { dao.delete(id) }

    fun setEnabled(id: Long, enabled: Boolean) = change {
        dao.setEnabled(id, enabled, System.currentTimeMillis())
    }

    fun dismissError() {
        error.value = null
    }

    companion object {
        private const val STOP_TIMEOUT = 5_000L

        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                AutoCategoryRulesViewModel(app.database.autoCategoryRuleDao())
            }
        }
    }
}
