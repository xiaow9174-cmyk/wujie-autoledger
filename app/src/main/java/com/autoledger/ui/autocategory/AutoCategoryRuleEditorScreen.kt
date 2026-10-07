package com.autoledger.ui.autocategory

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.autoledger.data.local.AutoCategoryRuleEntity
import com.autoledger.data.model.Category
import com.autoledger.data.model.MatchField
import com.autoledger.data.model.MatchType
import com.autoledger.data.model.RuleDirection
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.common.SegmentedControl
import com.autoledger.ui.common.LedgerSwitch
import com.autoledger.ui.theme.LedgerCanvas
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerMuted

/**
 * 规则编辑页：新增与编辑共用一个页面，靠 `id` 区分。
 *
 * 关键词不做任何「聪明」的自动补全——用户打什么就是什么，保存前只 trim。
 * 目标分类**不给默认值**：没选就不让保存，否则一条默认成「餐饮」的规则会在用户
 * 没注意时把一批账改错分类。
 */
@Composable
fun AutoCategoryRuleEditorScreen(
    id: Long,
    prefillField: String?,
    prefillValue: String?,
    prefillCategory: String?,
    prefillDirection: String?,
    onBack: () -> Unit,
    onSaved: () -> Unit,
    viewModel: AutoCategoryRulesViewModel = viewModel(factory = AutoCategoryRulesViewModel.Factory),
) {
    var draft by remember { mutableStateOf<RuleDraft?>(null) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        val existing = viewModel.load(id)
        draft = if (existing != null) {
            RuleDraft.from(existing)
        } else {
            RuleDraft.new(prefillField, prefillValue, prefillCategory, prefillDirection)
        }
        loaded = true
    }

    val current = draft
    if (!loaded || current == null) {
        Column(
            Modifier.fillMaxSize().background(LedgerCanvas),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) { Text("载入中…", style = MaterialTheme.typography.bodyMedium, color = LedgerMuted) }
        return
    }

    Column(Modifier.fillMaxSize().background(LedgerCanvas)) {
        ScreenHeader(title = if (id > 0L) "编辑规则" else "新增规则", onBack = onBack)

        Column(
            Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            FieldBlock("规则名称（可留空）") {
                TextInput(
                    value = current.name,
                    onValueChange = { draft = current.copy(name = it) },
                    placeholder = "留空时自动生成：关键词 → 分类",
                )
            }

            FieldBlock("匹配字段") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    SegmentedControl(
                        labels = MatchField.entries.map { it.label },
                        selectedIndex = current.matchField.ordinal,
                        onSelect = { index -> draft = current.copy(matchField = MatchField.entries[index]) },
                    )
                    // 「来源」在本项目里就是通知包名。不说清楚的话，用户会拿商户名去填来源，
                    // 规则永远命中不了，还会以为是程序出错。
                    Text(
                        "来源 = 通知包名（如 com.icbc）；商户 = merchant；交易文本 = 通知原文。",
                        style = MaterialTheme.typography.bodySmall,
                        color = LedgerMuted,
                    )
                }
            }

            FieldBlock("匹配方式") {
                SegmentedControl(
                    labels = MatchType.entries.map { it.label },
                    selectedIndex = current.type.ordinal,
                    onSelect = { index -> draft = current.copy(type = MatchType.entries[index]) },
                )
            }

            FieldBlock("匹配关键词（必填）") {
                TextInput(
                    value = current.value,
                    onValueChange = { draft = current.copy(value = it) },
                    placeholder = "例如：暨南大学",
                )
            }

            FieldBlock("交易方向") {
                SegmentedControl(
                    labels = RuleDirection.entries.map { it.label },
                    selectedIndex = current.direction.ordinal,
                    onSelect = { index -> draft = current.copy(direction = RuleDirection.entries[index]) },
                )
            }

            FieldBlock("目标分类") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Category.entries.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            row.forEach { candidate ->
                                CategoryChoice(
                                    label = candidate.label,
                                    selected = current.category == candidate,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    draft = current.copy(category = candidate)
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }

            FieldBlock("状态") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("启用", style = MaterialTheme.typography.bodyMedium, color = LedgerInk)
                        Text(
                            "停用后保留规则，但不再参与匹配",
                            style = MaterialTheme.typography.bodySmall,
                            color = LedgerMuted,
                        )
                    }
                    LedgerSwitch(checked = current.enabled, onCheckedChange = { draft = current.copy(enabled = it) })
                }
            }

            current.preview?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = LedgerMuted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }

            val valid = current.isSaveable
            Button(
                onClick = {
                    viewModel.save(current.toEntity())
                    onSaved()
                },
                enabled = valid,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LedgerGreen),
            ) {
                Text("保存规则", style = MaterialTheme.typography.titleMedium, color = Color.White)
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun FieldBlock(label: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = LedgerMuted)
        content()
    }
}

@Composable
private fun TextInput(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    Box(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White)
            .padding(horizontal = 14.dp, vertical = 13.dp),
    ) {
        if (value.isEmpty()) {
            Text(placeholder, style = MaterialTheme.typography.bodyMedium, color = Color(0xFFAFB8B3))
        }
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = TextStyle(fontSize = 14.sp, color = LedgerInk),
            cursorBrush = SolidColor(LedgerGreen),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun CategoryChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) LedgerGreen else Color(0xFFF3F6F4))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) Color.White else LedgerMuted,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

/**
 * 编辑页的草稿。
 *
 * 单独一层而不是直接改实体：实体里有 `id` / `createdAt` / `updatedAt` 这些不该被表单碰的字段，
 * 草稿只承载用户能编辑的部分，保存时才组装成实体。
 */
private data class RuleDraft(
    val id: Long,
    val name: String,
    val matchField: MatchField,
    val type: MatchType,
    val value: String,
    val direction: RuleDirection,
    val category: Category?,
    val enabled: Boolean,
    val priority: Int,
    val createdAt: Long,
) {
    val isSaveable: Boolean get() = value.isNotBlank() && category != null

    /** 实时给用户看最终会长什么样：`来源 · 包含 · 暨南大学`。 */
    val preview: String?
        get() {
            if (!isSaveable) return null
            val keyword = value.trim()
            val nameOrDefault = name.trim().ifEmpty { "$keyword → ${category!!.label}" }
            return "将保存：$nameOrDefault（${matchField.label} ${type.label} $keyword，" +
                "${direction.label} → ${category!!.label}）"
        }

    fun toEntity(): AutoCategoryRuleEntity {
        val keyword = value.trim()
        val resolvedName = name.trim().ifEmpty { "$keyword → ${category!!.label}" }
        val now = System.currentTimeMillis()
        return AutoCategoryRuleEntity(
            id = id,
            name = resolvedName,
            matchField = matchField,
            matchType = type,
            matchValue = keyword,
            transactionDirection = direction,
            targetCategory = category!!,
            enabled = enabled,
            priority = priority,
            createdAt = if (createdAt > 0L) createdAt else now,
            updatedAt = now,
        )
    }

    companion object {
        fun from(rule: AutoCategoryRuleEntity) = RuleDraft(
            id = rule.id,
            name = rule.name,
            matchField = rule.matchField,
            type = rule.matchType,
            value = rule.matchValue,
            direction = rule.transactionDirection,
            category = rule.targetCategory,
            enabled = rule.enabled,
            priority = rule.priority,
            createdAt = rule.createdAt,
        )

        /** 新建：预填来自「创建规则」提示，没预填就给一组最常用的默认值。 */
        fun new(field: String?, value: String?, category: String?, direction: String?) = RuleDraft(
            id = 0L,
            name = "",
            matchField = MatchField.entries.firstOrNull { it.name == field } ?: MatchField.SOURCE,
            type = MatchType.CONTAINS,
            value = value.orEmpty(),
            direction = RuleDirection.entries.firstOrNull { it.name == direction } ?: RuleDirection.ANY,
            category = Category.entries.firstOrNull { it.name == category },
            enabled = true,
            priority = AutoCategoryRuleEntity.DEFAULT_PRIORITY,
            createdAt = 0L,
        )
    }
}
