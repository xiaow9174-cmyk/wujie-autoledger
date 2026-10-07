package com.autoledger.ui.customcategory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.data.local.CustomCategoryEntity
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.model.CategorySelection
import com.autoledger.ui.common.CategoryOptionBadge
import com.autoledger.ui.common.ReferenceCard
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerLine
import com.autoledger.ui.theme.LedgerMuted

/**
 * 分类管理。
 *
 * 分成「系统分类」和「我的分类」两块：系统分类只展示不给删除入口——
 * 删掉它意味着历史上成百上千笔账单的分类同时失效，而且没有别的东西能兜住。
 *
 * 删除自定义分类时，**先看有几笔账单在用**：没人用就直接确认删；有人用则必须先选一个
 * 替代分类，把账单改绑过去再删。这条路径的实现见 [com.autoledger.data.repository.CustomCategoryRepository]。
 */
@Composable
fun CategoryManagementScreen(
    onBack: () -> Unit,
    viewModel: CustomCategoryViewModel = viewModel(factory = CustomCategoryViewModel.Factory),
) {
    val options by viewModel.options.collectAsStateWithLifecycle()
    val error by viewModel.editorError.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<CategoryOption.Custom?>(null) }
    var creating by remember { mutableStateOf(false) }
    // 一个删除意图 + 一个用量查询结果，据此决定弹「直接删」还是「先改绑」。
    var deleteTarget by remember { mutableStateOf<CategoryOption.Custom?>(null) }
    val usage by viewModel.usageCount.collectAsStateWithLifecycle()
    var replaceTarget by remember { mutableStateOf<CategorySelection?>(null) }

    val builtIns = options.filter { it.builtIn != null }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader(title = "分类管理", onBack = onBack) }
        item {
            Text(
                "系统分类随应用自带，不可删除；下面的「我的分类」可以新建、改名、换图标颜色和删除。",
                style = MaterialTheme.typography.bodySmall,
                color = LedgerMuted,
            )
        }
        if (message.isNotBlank()) {
            item { Text(message, style = MaterialTheme.typography.bodySmall, color = LedgerGreen) }
        }

        item {
            SectionTitle("系统分类")
            ReferenceCard(radius = 20.dp) {
                builtIns.forEach { option ->
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CategoryOptionBadge(option, size = 34.dp)
                        Text(option.name, style = MaterialTheme.typography.bodyMedium, color = LedgerInk)
                    }
                }
            }
        }

        item {
            SectionTitle("我的分类")
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    "共 ${options.size - builtIns.size} 个",
                    style = MaterialTheme.typography.bodySmall,
                    color = LedgerMuted,
                )
                Text(
                    "＋ 新建分类",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = LedgerGreen,
                    modifier = Modifier
                        .background(LedgerGreen.copy(alpha = 0.10f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                        .clickable { creating = true },
                )
            }
        }

        // filterIsInstance 直接给出具体子类型，下面省掉每次读 id 都要写一遍的强制转换。
        val customOptions = options.filterIsInstance<CategoryOption.Custom>()
        if (customOptions.isEmpty()) {
            item {
                ReferenceCard(radius = 20.dp) {
                    Text(
                        "还没有自定义分类。新建一个之后，它会立刻出现在记一笔和改分类的选项里。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LedgerMuted,
                        modifier = Modifier.padding(14.dp),
                    )
                }
            }
        } else {
            items(customOptions, key = { it.key }) { option ->
                ReferenceCard(radius = 20.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        CategoryOptionBadge(option, size = 34.dp)
                        Text(option.name, style = MaterialTheme.typography.bodyMedium, color = LedgerInk, modifier = Modifier.weight(1f))
                        TextButton(onClick = { editing = option }) { Text("编辑") }
                        TextButton(onClick = { deleteTarget = option; viewModel.queryUsage(option.id) }) { Text("删除", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }

    // ── 新建 / 编辑 ────────────────────────────────────────────
    val draft = editing?.let { CategoryDraft(it.name, it.iconKey, it.tintKey) } ?: CategoryDraft.new
    if (creating || editing != null) {
        CategoryEditorDialog(
            title = if (editing == null) "新建分类" else "编辑分类",
            initial = draft,
            error = error,
            onConfirm = { input ->
                if (editing == null) {
                    viewModel.create(input.name, input.iconKey, input.tintKey) { creating = false; viewModel.clearError() }
                } else {
                    viewModel.save(editing?.id ?: return@CategoryEditorDialog, input.name, input.iconKey, input.tintKey) { editing = null; viewModel.clearError() }
                }
            },
            onDismiss = { creating = false; editing = null; viewModel.clearError() },
        )
    }

    // ── 删除：先等用量查回来，再按「有没有账单在用」走不同路径 ────
    // 用量还没回来（null）时什么都不弹：弹了就会读到上一次的计数，
    // 那可能是个**别的分类**的数字，用户会在错误的提示里确认删除。
    deleteTarget?.let { target ->
        if (usage != null) {
            if (usage == 0) {
                AlertDialog(
                    onDismissRequest = { deleteTarget = null },
                    title = { Text("删除分类？") },
                    text = { Text("「${target.name}」还没有被任何账单使用，删除后不会影响任何账单。") },
                    confirmButton = {
                        TextButton(onClick = {
                            viewModel.deleteUnused(target.id) { deleteTarget = null }
                        }) { Text("删除") }
                    },
                    dismissButton = { TextButton(onClick = { deleteTarget = null }) { Text("取消") } },
                )
            } else {
                val targetOptions = options.filter { it.customId != target.id }
                AlertDialog(
                    onDismissRequest = { deleteTarget = null; replaceTarget = null },
                    title = { Text("该分类正在被 ${usage} 笔账单使用") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "删除前需要先把这些账单改绑到另一个分类，否则它们的分类会凭空消失。请选择替换目标：",
                                style = MaterialTheme.typography.bodySmall,
                                color = LedgerMuted,
                            )
                            targetOptions.forEach { option ->
                                val selected = replaceTarget == selectionOf(option)
                                Row(
                                    modifier = Modifier.fillMaxWidth()
                                        .clickable { replaceTarget = selectionOf(option) },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(selected = selected, onClick = { replaceTarget = selectionOf(option) })
                                    Text(option.name, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    },
                    confirmButton = {
                        val current = replaceTarget
                        TextButton(
                            enabled = current != null,
                            onClick = {
                                viewModel.replaceAndDelete(target.id, current!!) { deleteTarget = null; replaceTarget = null }
                            },
                        ) { Text("替换并删除") }
                    },
                    dismissButton = {
                        TextButton(onClick = { deleteTarget = null; replaceTarget = null }) { Text("取消") }
                    },
                )
            }
        }
    }
}

/** 替换目标用独立类型表达，避免拿「展示用」的 option 直接当写库参数。 */
private fun selectionOf(option: CategoryOption): CategorySelection = when (option) {
    is CategoryOption.BuiltIn -> CategorySelection.BuiltIn(option.category)
    is CategoryOption.Custom -> CategorySelection.Custom(option.id)
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, style = MaterialTheme.typography.titleSmall, color = LedgerInk, modifier = Modifier.padding(top = 4.dp))
}
