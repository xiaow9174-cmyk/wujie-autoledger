package com.autoledger.ui.customcategory

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autoledger.data.model.CustomCategoryThemes
import com.autoledger.ui.common.customCategoryTint
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerLine
import com.autoledger.ui.theme.LedgerMuted

/**
 * 分类在编辑中的草稿。
 *
 * 图标与颜色**只从内置集合里选**，不接受自由输入：用户上传图片或敲一串颜色值，
 * glyph / tint 就没有确定来源，同一个分类在每页可能长成两个样。集合封闭，展示必然一致。
 */
data class CategoryDraft(val name: String, val iconKey: String, val tintKey: String) {
    companion object {
        /** 新建时的起点：名字留空，图标与颜色取稳定默认值，不随机。 */
        val new = CategoryDraft("", CustomCategoryThemes.DEFAULT_ICON, CustomCategoryThemes.DEFAULT_TINT)
    }
}

/**
 * 新建 / 编辑自定义分类。
 *
 * 两种操作共用一个对话框（`id` 由调用方决定），否则图标与颜色的选择规则会在两处漂移。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CategoryEditorDialog(
    title: String,
    initial: CategoryDraft,
    error: String?,
    onConfirm: (CategoryDraft) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(initial.name) }
    var iconKey by remember { mutableStateOf(initial.iconKey) }
    var tintKey by remember { mutableStateOf(initial.tintKey) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium, color = LedgerInk) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("分类名称") },
                    singleLine = true,
                    isError = error != null,
                    supportingText = error?.let { { Text(it, color = MaterialTheme.colorScheme.error) } },
                    modifier = Modifier.fillMaxWidth(),
                )

                Text("图标", style = MaterialTheme.typography.titleSmall, color = LedgerMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CustomCategoryThemes.iconKeys.forEach { key ->
                        val selected = key == iconKey
                        val tint = customCategoryTint(tintKey)
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(if (selected) LedgerGreen else tint.copy(alpha = 0.14f))
                                .clickable { iconKey = key },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                CustomCategoryThemes.glyphOf(key),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selected) Color.White else tint,
                            )
                        }
                    }
                }

                Text("颜色", style = MaterialTheme.typography.titleSmall, color = LedgerMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CustomCategoryThemes.tintKeys.forEach { key ->
                        val selected = key == tintKey
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(RoundedCornerShape(11.dp))
                                .background(customCategoryTint(key))
                                .border(
                                    width = if (selected) 2.dp else 1.dp,
                                    color = if (selected) LedgerGreen else LedgerLine,
                                    shape = RoundedCornerShape(11.dp),
                                )
                                .clickable { tintKey = key },
                        )
                    }
                }

                // 预览放在保存之前，用户不必先存进列表再回头翻一眼改没改对。
                Text("预览", style = MaterialTheme.typography.titleSmall, color = LedgerMuted)
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(customCategoryTint(tintKey).copy(alpha = 0.14f))
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        CustomCategoryThemes.glyphOf(iconKey),
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        color = customCategoryTint(tintKey),
                    )
                    Text(
                        name.ifBlank { "分类名称" },
                        style = MaterialTheme.typography.labelLarge,
                        color = LedgerInk,
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(CategoryDraft(name, iconKey, tintKey)) }) { Text("保存") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}
