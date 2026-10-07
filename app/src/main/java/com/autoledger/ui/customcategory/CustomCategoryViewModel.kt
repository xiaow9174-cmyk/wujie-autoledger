package com.autoledger.ui.customcategory

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.model.CategorySelection
import com.autoledger.data.repository.CustomCategoryRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * 自定义分类的状态。
 *
 * 选项列表直接由 Room Flow 派生，所以**任何地方删掉或改名一个分类，
 * 记一笔、改分类、管理页三处会同时刷新**，不需要重启 App，也不需要手工同步状态。
 */
class CustomCategoryViewModel(
    private val repository: CustomCategoryRepository,
) : ViewModel() {

    /**
     * 选择器的数据源：内置分类在前、自定义在后。
     *
     * 由 Room Flow 派生而不是手工维护一份快照——分类一改，依赖它的每处 UI 自动更新。
     */
    val options: StateFlow<List<CategoryOption>> = repository.observe()
        .map { customs -> CategoryOption.all(customs = customs) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CategoryOption.all())

    val customs = repository.observe()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList<CustomCategoryEntity>())

    /** 新建 / 编辑对话框要显示的错误。置 null 表示可以下一次输入。 */
    private val _editorError = MutableStateFlow<String?>(null)
    val editorError = _editorError.asStateFlow()

    private val _message = MutableStateFlow("")
    val message = _message.asStateFlow()

    /** 正在删除的分类被多少笔账单引用；0 表示可以直接删。 */
    private val _usageCount = MutableStateFlow<Int?>(null)
    val usageCount = _usageCount.asStateFlow()

    fun clearError() { _editorError.value = null }

    /**
     * 新建分类。成功时回调构造好的 [CategoryOption.Custom]——
     * 记一笔页拿到它就能立刻选中，不必等 Room Flow 下一帧回来。
     */
    fun create(
        name: String,
        iconKey: String,
        tintKey: String,
        onCreated: (CategoryOption.Custom) -> Unit,
    ) = runCatching("分类创建失败") {
        val id = repository.create(name, iconKey, tintKey)
        val row = repository.find(id) ?: throw IllegalArgumentException("分类创建失败")
        _editorError.value = null
        onCreated(CategoryOption.of(row))
    }

    fun save(id: Long, name: String, iconKey: String, tintKey: String, onSaved: () -> Unit) =
        runCatching("分类保存失败") {
            repository.update(id, name, iconKey, tintKey)
            _editorError.value = null
            onSaved()
        }

    /**
     * 删除前先问用了几笔，UI 据此决定走「直接删」还是「先改绑」。
     *
     * 先置 null 再查：否则上一次的计数会先闪出来，用户可能在查到之前就点了确认，
     * 那时读到的是**别的分类**的用量。
     */
    fun queryUsage(id: Long) = viewModelScope.launch {
        _usageCount.value = null
        _usageCount.value = withContext(Dispatchers.IO) { repository.usageCount(id) }
    }

    fun deleteUnused(id: Long, onDone: () -> Unit) = runCatching("分类删除失败") {
        repository.deleteUnused(id)
        _message.value = "已删除分类，账单未改动"
        onDone()
    }

    fun replaceAndDelete(id: Long, target: CategorySelection, onDone: (Int) -> Unit) =
        runCatching("分类删除失败") {
            val usage = repository.usageCount(id)
            repository.replaceAndDelete(id, target)
            _message.value = "已删除分类，$usage 笔账单已改绑"
            onDone(usage)
        }

    /** 统一的异常兜底：名称校验失败要显示给用户，其他异常也不能只在日志里消失。 */
    private fun runCatching(fallback: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: Exception) {
                // 名称校验与数据库失败都要落到对话框上，不能只在日志里消失。
                _editorError.value = e.message ?: fallback
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                CustomCategoryViewModel(app.customCategoryRepository)
            }
        }
    }
}
