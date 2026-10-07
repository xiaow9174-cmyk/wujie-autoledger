package com.autoledger.ui.developer

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.autoledger.ui.common.ScreenHeader
import com.autoledger.ui.theme.LedgerInk

/**
 * 开发者留言。
 *
 * 内容是作者写好的原文，代码只负责把它原样显示出来：不解析、不重排、不截断、
 * 不加标题也不加结尾。行高比正文默认值更松一些——这是通篇不带小标题的连续长文，
 * 行距紧一点就会糊成一片。
 *
 * 只读页面：没有输入框、没有数据库、没有网络。正文随 APK 打包，重启后照样读得到。
 */
@Composable
fun DeveloperMessageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    // 约 7 KB 的本地资源，读一次即可；用 remember 保证重组不会反复读。
    val message = remember { DeveloperMessageText.read(context) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(title = "写在最后", onBack = onBack)
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = LedgerInk,
                lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.5,
            )
        }
    }
}
