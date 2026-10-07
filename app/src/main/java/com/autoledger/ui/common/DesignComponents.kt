package com.autoledger.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autoledger.data.model.Category
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.model.CustomCategoryThemes
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerLine
import com.autoledger.ui.theme.LedgerMuted
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

/** Display formatting stays separate from BigDecimal storage and calculations. */
object LedgerMoney {
    fun display(value: BigDecimal): String {
        val formatter = DecimalFormat("#,##0.00", DecimalFormatSymbols(Locale.US))
        return "¥" + formatter.format(value.setScale(2, RoundingMode.HALF_UP))
    }
}

@Composable
fun ReferenceCard(
    modifier: Modifier = Modifier,
    containerColor: Color = Color.White,
    outline: Color? = LedgerLine,
    radius: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(radius)
    Column(
        modifier = modifier.fillMaxWidth()
            .background(containerColor, shape)
            .then(if (outline == null) Modifier else Modifier.border(1.dp, outline, shape)),
        content = content,
    )
}

/**
 * 分段控件：浅灰轨道 + 白色浮起选中块。
 * 参考稿里账单/统计/记一笔三处是同一套视觉，所以只实现一次。
 */
@Composable
fun SegmentedControl(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 36.dp,
) {
    Row(
        modifier = modifier.fillMaxWidth()
            .background(Color(0xFFF1F3F2), RoundedCornerShape(14.dp))
            .padding(4.dp)
            .height(height),
    ) {
        labels.forEachIndexed { index, label ->
            val selected = index == selectedIndex
            Box(
                modifier = Modifier.weight(1f).fillMaxHeight()
                    .then(
                        if (selected) {
                            Modifier.shadow(2.dp, RoundedCornerShape(11.dp), clip = false, ambientColor = Color(0x14000000), spotColor = Color(0x14000000))
                        } else {
                            Modifier
                        },
                    )
                    .background(if (selected) Color.White else Color.Transparent, RoundedCornerShape(11.dp))
                    .clickable { onSelect(index) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (selected) LedgerInk else LedgerMuted,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
    }
}

/** 设置页与预算页的开关共用一份配色，避免两处绿不一致。 */
@Composable
fun LedgerSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White,
            checkedTrackColor = LedgerGreen,
            checkedBorderColor = LedgerGreen,
            uncheckedThumbColor = Color.White,
            uncheckedTrackColor = Color(0xFFE4E9E6),
            uncheckedBorderColor = Color(0xFFD4DCD7),
        ),
    )
}

/**
 * 分类徽标：参考稿统一用分类首字 + 淡色底，而不是 Material 图标。
 * 明细、账单、统计、记一笔四处共用，同一个分类在每页长得一样。
 */
fun categoryGlyph(category: Category?): String = when (category) {
    Category.FOOD -> "餐"
    Category.TRANSPORT -> "车"
    Category.SHOPPING -> "购"
    Category.ENTERTAINMENT -> "乐"
    Category.UTILITIES -> "缴"
    Category.MEDICAL -> "医"
    Category.EDUCATION -> "学"
    Category.HOUSING -> "住"
    Category.TRAVEL -> "旅"
    Category.DIGITAL -> "数"
    Category.TRANSFER -> "转"
    Category.OTHER -> "…"
    null -> "账"
}

fun categoryTint(category: Category?): Color = when (category) {
    Category.FOOD -> Color(0xFFED9A4A)
    Category.TRANSPORT -> Color(0xFF5F9F86)
    Category.SHOPPING -> Color(0xFFE88A91)
    Category.ENTERTAINMENT -> Color(0xFF9078C9)
    Category.UTILITIES -> Color(0xFF54A7A4)
    Category.MEDICAL -> Color(0xFFE47779)
    Category.EDUCATION -> Color(0xFF7294C7)
    Category.HOUSING -> Color(0xFFBF8D67)
    Category.TRAVEL -> Color(0xFF5F9BC4)
    Category.DIGITAL -> Color(0xFF6687A7)
    Category.TRANSFER -> Color(0xFF8E9B94)
    Category.OTHER -> Color(0xFF9B91A9)
    null -> Color(0xFF765787)
}

/**
 * 配色 key → [Color]。只认 [CustomCategoryThemes.TINTS] 里那几个，
 * 未知 key 落到默认色——用户看不出这个 key 从哪来，但看到的一定是设计系统里的颜色。
 */
fun customCategoryTint(tintKey: String): Color {
    val hex = CustomCategoryThemes.colorOf(tintKey).removePrefix("#").toLong(16)
    return Color(hex or 0xFF000000)
}

/**
 * 统一的分类展示层：内置分类与自定义分类走同一个入口，调用方不必到处判断
 * 「有没有 customCategoryId」——这正是 [CategoryOption] 存在的意义。
 *
 * [categoryGlyph] / [categoryTint] 的枚举版本保留不动，它们仍是现有调用点的入口。
 */
fun categoryGlyph(option: CategoryOption?): String = when (option) {
    null -> "账"
    is CategoryOption.BuiltIn -> categoryGlyph(option.category)
    is CategoryOption.Custom -> CustomCategoryThemes.glyphOf(option.iconKey)
}

fun categoryTint(option: CategoryOption?): Color = when (option) {
    null -> categoryTint(null as Category?)
    is CategoryOption.BuiltIn -> categoryTint(option.category)
    is CategoryOption.Custom -> customCategoryTint(option.tintKey)
}

/** [CategoryBadge] 的选项版，同样的尺寸与圆角，保证同一分类在每页长得一样。 */
@Composable
fun CategoryOptionBadge(option: CategoryOption?, modifier: Modifier = Modifier, size: Dp = 38.dp) {
    val tint = categoryTint(option)
    Box(
        modifier = modifier.size(size).background(tint.copy(alpha = 0.14f), RoundedCornerShape(size / 2.4f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = categoryGlyph(option),
            color = tint,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.42f).sp,
        )
    }
}

@Composable
fun CategoryBadge(category: Category?, modifier: Modifier = Modifier, size: Dp = 38.dp) {
    val tint = categoryTint(category)
    Box(
        modifier = modifier.size(size).background(tint.copy(alpha = 0.14f), RoundedCornerShape(size / 2.4f)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = categoryGlyph(category),
            color = tint,
            fontWeight = FontWeight.Bold,
            fontSize = (size.value * 0.42f).sp,
        )
    }
}

