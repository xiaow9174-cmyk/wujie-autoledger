package com.autoledger.ui.manual

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.Surface
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.common.SegmentedControl
import com.autoledger.ui.common.categoryGlyph
import com.autoledger.ui.common.categoryTint
import com.autoledger.ui.theme.LedgerCanvas
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerGreenSoft
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerLine
import com.autoledger.ui.theme.LedgerMuted
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.autoledger.AutoLedgerApp
import com.autoledger.data.model.Category
import com.autoledger.data.model.CategoryOption
import com.autoledger.data.model.TransactionType
import com.autoledger.ui.customcategory.CategoryDraft
import com.autoledger.ui.customcategory.CategoryEditorDialog
import com.autoledger.ui.customcategory.CustomCategoryViewModel
import com.autoledger.data.repository.TransactionRepository
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch

/**
 * 手动记账。
 *
 * 用户亲手输入的数据属于**用户确认事实**（`userConfirmed = true`），
 * 与通知解析出来的「推测」在语义上完全不同；金额 String → BigDecimal，全程不经过浮点。
 */
class AddTransactionViewModel(private val repository: TransactionRepository) : ViewModel() {

    val error = MutableStateFlow<String?>(null)

    private val _saved = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val saved = _saved.asSharedFlow()

    fun save(
        amountText: String,
        type: TransactionType,
        category: Category?,
        date: LocalDate,
        time: LocalTime,
        merchant: String,
        note: String,
        customCategoryId: Long? = null,
    ) {
        viewModelScope.launch {
            try {
                val amount: BigDecimal = TransactionRepository.parseAmount(amountText)
                val occurredAt = date.atTime(time).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                repository.saveManual(
                    amount = amount,
                    type = type,
                    occurredAt = occurredAt,
                    merchant = merchant,
                    note = note,
                    category = category,
                    customCategoryId = customCategoryId,
                )
                error.value = null
                _saved.tryEmit(Unit)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error.value = e.message ?: "保存失败，请重试"
            }
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val app = this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as AutoLedgerApp
                AddTransactionViewModel(app.transactionRepository)
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun AddTransactionScreen(
    onBack: () -> Unit,
    viewModel: AddTransactionViewModel = viewModel(factory = AddTransactionViewModel.Factory),
) {
    val error by viewModel.error.collectAsStateWithLifecycle()

    var type by remember { mutableStateOf(TransactionType.EXPENSE) }
    // 选中的既可能是内置枚举也可能是自定义分类，用统一的选项表达，UI 里不必到处判空 id。
    var selected by remember { mutableStateOf<CategoryOption?>(null) }
    var creatingCategory by remember { mutableStateOf(false) }
    val categoryViewModel: CustomCategoryViewModel = viewModel(factory = CustomCategoryViewModel.Factory)
    val categoryOptions by categoryViewModel.options.collectAsStateWithLifecycle()
    val categoryError by categoryViewModel.editorError.collectAsStateWithLifecycle()
    var amount by remember { mutableStateOf("") }
    var merchant by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var date by remember { mutableStateOf(LocalDate.now()) }
    var time by remember { mutableStateOf(LocalTime.now().withSecond(0)) }
    var showDatePicker by remember { mutableStateOf(false) }
    var showTimePicker by remember { mutableStateOf(false) }

    val amountValid = runCatching { TransactionRepository.parseAmount(amount) }.isSuccess
    val canSave = amountValid

    Column(
        modifier = Modifier.fillMaxSize().background(LedgerCanvas),
    ) {
        ScreenHeader(title = "记一笔", onBack = onBack)
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SegmentedControl(
                labels = listOf("支出", "收入", "退款", "转账"),
                selectedIndex = type.ordinal,
                onSelect = { index -> type = TransactionType.entries[index] },
                height = 38.dp,
            )

            Column(
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(Color.White)
                    .padding(horizontal = 18.dp, vertical = 15.dp),
            ) {
                Text("金额", color = LedgerMuted, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("¥", color = LedgerInk, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.size(6.dp))
                    BasicTextField(
                        value = amount,
                        onValueChange = { amount = it },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        textStyle = MaterialTheme.typography.headlineMedium.copy(color = LedgerInk),
                        cursorBrush = SolidColor(LedgerGreen),
                        decorationBox = { inner ->
                            Box {
                                if (amount.isEmpty()) Text("0.00", style = MaterialTheme.typography.headlineMedium.copy(color = Color(0xFFCDD4D0)))
                                inner()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    if (amount.isNotEmpty() && !amountValid) "金额需大于 0，最多两位小数" else "精确记账，不经过浮点",
                    color = if (amount.isNotEmpty() && !amountValid) MaterialTheme.colorScheme.error else LedgerMuted,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }

            if (type == TransactionType.EXPENSE) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("选择分类", style = MaterialTheme.typography.titleMedium, color = LedgerInk, modifier = Modifier.weight(1f))
                        Text("全部", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
                    }
                    categoryOptions.chunked(4).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            row.forEach { candidate ->
                                CategoryTile(candidate, selected = selected == candidate, modifier = Modifier.weight(1f)) {
                                    selected = if (selected == candidate) null else candidate
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                    NewCategoryTile(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { creatingCategory = true },
                    )
                    Text("未选择时将记为未分类", style = MaterialTheme.typography.bodySmall, color = LedgerMuted)
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DetailField("日期", "${date.monthValue}月${date.dayOfMonth}日", Icons.Outlined.CalendarMonth,
                    Modifier.weight(1f), onClick = { showDatePicker = true })
                DetailField("时间", "%02d:%02d".format(time.hour, time.minute), Icons.Outlined.MoreHoriz,
                    Modifier.weight(1f), onClick = { showTimePicker = true })
            }
            InputCard(
                title = if (type == TransactionType.TRANSFER) "转账对象" else "商户",
                value = merchant, placeholder = if (type == TransactionType.TRANSFER) "填写对象名称" else "填写商户名称（选填）",
                onValueChange = { merchant = it },
            )
            InputCard(title = "备注", value = note, placeholder = "添加备注（选填）", onValueChange = { note = it })
            error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
            Button(
                onClick = {
                    // 自定义分类时分类列填兜底的「其他」，真分类走 customCategoryId——
                    // 这样统计、备份、删除改绑都能沿用原来那一列的语义，老账单一个字节都不用改。
                    viewModel.save(
                        amountText = amount,
                        type = type,
                        category = selected?.builtIn ?: selected?.let { Category.OTHER },
                        date = date,
                        time = time,
                        merchant = merchant,
                        note = note,
                        customCategoryId = selected?.customId,
                    )
                },
                enabled = canSave,
                modifier = Modifier.fillMaxWidth().height(50.dp),
                shape = RoundedCornerShape(15.dp),
                colors = ButtonDefaults.buttonColors(containerColor = LedgerGreen),
            ) {
                Text(
                    "保存这笔" + when (type) {
                        TransactionType.INCOME -> "收入"
                        TransactionType.REFUND -> "退款"
                        TransactionType.TRANSFER -> "转账"
                        TransactionType.EXPENSE -> "支出"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = Color.White,
                )
            }
            Spacer(Modifier.height(8.dp))
        }
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { millis ->
                            date = Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()
                        }
                        showDatePicker = false
                    },
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("取消") } },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showTimePicker) {
        val pickerState = rememberTimePickerState(
            initialHour = time.hour,
            initialMinute = time.minute,
            is24Hour = true,
        )
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { showTimePicker = false },
            title = { Text("选择时间") },
            text = { TimePicker(state = pickerState) },
            confirmButton = {
                TextButton(
                    onClick = {
                        time = LocalTime.of(pickerState.hour, pickerState.minute)
                        showTimePicker = false
                    },
                ) { Text("确定") }
            },
            dismissButton = { TextButton(onClick = { showTimePicker = false }) { Text("取消") } },
        )
    }

    if (creatingCategory) {
        // 新建后立刻回到选择器并选中——用户不该为了建一个分类退出记账再进来。
        CategoryEditorDialog(
            title = "新建分类",
            initial = CategoryDraft.new,
            error = categoryError,
            onConfirm = { draft ->
                categoryViewModel.create(draft.name, draft.iconKey, draft.tintKey) {
                    selected = it
                    creatingCategory = false
                }
            },
            onDismiss = { creatingCategory = false; categoryViewModel.clearError() },
        )
    }

    androidx.compose.runtime.LaunchedEffect(Unit) {
        viewModel.saved.collect { onBack() }
    }
}

/**
 * 「＋ 新建分类」。刻意沿用分类宫格的尺寸与圆角，只把配色换成描边 + 加号，
 * 表达「这是个入口」；换一套视觉会让人以为它和上面的分类是并列的一类东西。
 */
@Composable
private fun NewCategoryTile(modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tint = LedgerMuted
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(17.dp))
                .background(tint.copy(alpha = .08f))
                .border(1.dp, tint.copy(alpha = .35f), RoundedCornerShape(17.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text("+", color = tint, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        }
        Text("新建分类", color = LedgerMuted, style = MaterialTheme.typography.labelMedium,
            textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun CategoryTile(option: CategoryOption, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val tint = categoryTint(option)
    val glyph = categoryGlyph(option)
    Column(
        modifier = modifier.clip(RoundedCornerShape(14.dp)).clickable(onClick = onClick).padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(17.dp))
                .background(if (selected) LedgerGreen else tint.copy(alpha = .14f))
                .then(if (selected) Modifier else Modifier.border(1.dp, tint.copy(alpha = .28f), RoundedCornerShape(17.dp))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                glyph,
                color = if (selected) Color.White else tint,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        Text(option.name, color = if (selected) LedgerGreen else LedgerInk,
            style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 1)
    }
}

@Composable
private fun DetailField(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Column(modifier.clip(RoundedCornerShape(16.dp)).background(Color.White).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp)) {
        Text(title, color = LedgerMuted, style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 7.dp)) {
            Icon(icon, contentDescription = null, tint = LedgerGreen, modifier = Modifier.size(16.dp))
            Text(value, color = LedgerInk, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 7.dp))
        }
    }
}

@Composable
private fun InputCard(title: String, value: String, placeholder: String, onValueChange: (String) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(horizontal = 15.dp, vertical = 12.dp)) {
        Text(title, color = LedgerMuted, style = MaterialTheme.typography.bodySmall)
        BasicTextField(
            value = value, onValueChange = onValueChange, singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(color = LedgerInk),
            cursorBrush = SolidColor(LedgerGreen),
            decorationBox = { inner -> Box(Modifier.padding(top = 7.dp)) { if (value.isEmpty()) Text(placeholder, color = Color(0xFFAFB8B3), style = MaterialTheme.typography.bodyMedium); inner() } },
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
