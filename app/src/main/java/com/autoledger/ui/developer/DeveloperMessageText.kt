package com.autoledger.ui.developer

import android.content.Context
import com.autoledger.R

/**
 * 开发者留言正文。
 *
 * 正文来自 `docs/developer-message.txt`，由构建前的复制**字节级**同步到
 * `res/raw/developer_message.txt`——那台开发机上的 `D:\...` 路径在手机上并不存在，
 * 所以正文必须随 APK 打包，运行时只读 APK 内部资源。
 *
 * ## 为什么解码单独抽成一个纯函数
 *
 * 中文乱码最常见的成因是「用了平台默认编码」。这里**显式**用 UTF-8，
 * 顺手兼容带 BOM 的源文件，并把 CRLF 归一成 LF（两者都是「一个换行」，
 * 但 `\r` 在某些排版路径下会渲染成一个可见的空格或方块）。
 * 抽成纯函数是为了让它能在 JVM 测试里直接跑，不必启动模拟器。
 *
 * 归一化只发生在**显示文本**上，打包进 APK 的资源文件与原始创作文件逐字节相同。
 */
object DeveloperMessageText {

    /** 字节 → 展示文本。显式 UTF-8，去 BOM，CRLF 归一到 LF。 */
    fun decode(bytes: ByteArray): String = bytes
        .toString(Charsets.UTF_8)
        .removePrefix("\uFEFF")
        .replace("\r\n", "\n")

    /** 从 APK 内部资源读取正文。约 7 KB，一次性读入，没有 IO 阻塞问题。 */
    fun read(context: Context): String =
        context.resources.openRawResource(R.raw.developer_message)
            .use { decode(it.readBytes()) }
}
