package com.autoledger.ui.developer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.autoledger.ui.common.ReferenceCard
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.theme.LedgerGreen
import com.autoledger.ui.theme.LedgerInk
import com.autoledger.ui.theme.LedgerLink

/** 声明的一节：小标题 + 若干段。 */
private data class StatementSection(val title: String, val paragraphs: List<String>)

/**
 * 声明正文。四节的划分与文字都是最终稿，不要在这里顺手润色——
 * 这类文本一旦被「优化」过，用户读到的就不再是作者说过的话。
 */
private val STATEMENT = listOf(
    StatementSection(
        "关于误解记账",
        listOf(
            "“误解记账”是一款以自动记录、简单整理和数据可控为目标的个人记账工具。",
            "我希望记账这件事尽量少打扰你，因此应用会尝试通过支付通知、交易信息和你的历史分类习惯，" +
                "自动识别金额、商户和消费分类。但自动识别并不可能始终准确，你可以随时修改任何一笔账单和分类结果。",
        ),
    ),
    StatementSection(
        "关于你的数据",
        listOf(
            "你的账单属于你，而不是属于这个 App。",
            "误解记账支持账单导入、导出以及数据备份，希望你随时都能够带走自己的数据，" +
                "而不是被绑定在某一个记账软件中。",
            "在未明确启用网络功能的情况下，账单、分类习惯和自动分类学习数据均在设备本地处理和保存，" +
                "不会因为“分类学习”而上传你的消费记录。",
        ),
    ),
    StatementSection(
        "关于自动分类",
        listOf(
            "误解记账会根据你主动修改或选择过的分类，逐渐学习你的个人记账习惯。" +
                "自动产生的分类结果不会无限自我学习，避免一次错误判断被不断放大。",
            "自动记账、商户识别和分类结果仅用于辅助记录，请在需要准确数据时自行核对。",
        ),
    ),
    StatementSection(
        "其他说明",
        listOf(
            "本应用仅作为个人收支记录与数据整理工具，不提供投资、金融、税务或其他专业意见。",
            "感谢你使用误解记账。",
            "希望它不是让你“更认真地记账”，而是让你可以少操心一点记账这件事。",
        ),
    ),
)

/**
 * 开发者声明。
 *
 * 分节而不是把整篇塞进一个 Text：一段话连着另一段话、中间没有小标题时，
 * 读者没有任何落脚点，长文会变成一堵墙。小节标题复用卡片标题的字号层级，
 * 与设置页其余部分保持一致。
 */
@Composable
fun DeveloperStatementScreen(
    onBack: () -> Unit,
    onOpenMessage: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 6.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { ScreenHeader(title = "开发者声明", onBack = onBack) }

        items(STATEMENT.size) { index ->
            val section = STATEMENT[index]
            ReferenceCard(radius = 20.dp) {
                Text(
                    section.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = LedgerGreen,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
                Column(
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    section.paragraphs.forEach { paragraph ->
                        Text(
                            paragraph,
                            style = MaterialTheme.typography.bodyMedium,
                            color = LedgerInk,
                        )
                    }
                }
            }
        }

        item {
            Column(Modifier.fillMaxWidth().padding(top = 4.dp, start = 4.dp)) {
                LinkText("查看更多 →", onOpenMessage)
            }
        }
    }
}

/**
 * 行内链接。
 *
 * 触控区靠 `.clickable` 之后的 padding 撑到 48dp，而不是只让文字本身可点——
 * 一行小字在手机上按十次错七次，等于没有入口。
 * `role = Role.Button` 让 TalkBack 读出「按钮」而不是干念一段文字。
 */
@Composable
private fun LinkText(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyLarge,
        color = LedgerLink,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 14.dp),
    )
}
