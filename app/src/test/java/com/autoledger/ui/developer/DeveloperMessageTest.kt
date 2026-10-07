package com.autoledger.ui.developer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 正文的完整性与编码。
 *
 * 这一页的价值全在「原样」两个字上：润色一个字、丢一个换行、把中文解成乱码，
 * 功能测试一个都不会红。所以这里用**逐字节比对**和**往返还原**来锁死，
 * 断言刻意不写死正文片段——作者以后改字不该让测试变红，但改错编码必须红。
 */
class DeveloperMessageTest {

    /** 从模块目录向上找到仓库根：Gradle 跑单测时的工作目录是 `app/`，但也可能被改。 */
    private fun repoFile(relative: String): File {
        var dir: File? = File(System.getProperty("user.dir")!!).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.exists()) return candidate
            dir = dir.parentFile
        }
        error("找不到 $relative")
    }

    private fun originalBytes() = repoFile("docs/developer-message.txt").readBytes()
    private fun packagedBytes() = repoFile("app/src/main/res/raw/developer_message.txt").readBytes()

    @Test
    fun packagedResourceIsByteIdenticalToTheOriginal() {
        assertArrayEquals(
            "打包进 APK 的资源必须与原始创作文件逐字节一致，否则「原文」就已经不是原文了",
            originalBytes(),
            packagedBytes(),
        )
    }

    @Test
    fun decodingChangesNothingButLineEndings() {
        // 把源文件的换行也归一成 LF 再比对：除了行尾，一个字符都不该变。
        // 丢字、吞段落、把换行变成空格、把全角标点换成半角，都会在这里暴露。
        // 两边都归一化，所以这条断言在 CRLF 与 LF 检出的仓库里都成立。
        val source = originalBytes().toString(Charsets.UTF_8).replace("\r\n", "\n")
        assertEquals(source, DeveloperMessageText.decode(originalBytes()))
    }

    @Test
    fun decodingNeverProducesReplacementOrMojibake() {
        val decoded = DeveloperMessageText.decode(originalBytes())
        assertFalse("出现 U+FFFD 说明解码路径不对", decoded.contains('�'))
        assertFalse("展示文本不该残留回车", decoded.contains('\r'))
        assertTrue("中文必须还在", decoded.any { it.code in 0x4E00..0x9FFF })
        // 「锟斤拷」是 GBK/UTF-8 反复转码的典型产物，出现即说明用了平台默认编码。
        assertFalse(decoded.contains("锟斤拷"))
    }

    @Test
    fun paragraphsAndBlankLinesSurvive() {
        val decoded = DeveloperMessageText.decode(originalBytes())
        val source = originalBytes().toString(Charsets.UTF_8).replace("\r\n", "\n")
        assertEquals(
            "空行数量必须一致，段落不能被合并",
            source.split("\n").count { it.isBlank() },
            decoded.split("\n").count { it.isBlank() },
        )
        assertEquals(source.length, decoded.length)
    }

    @Test
    fun leadingBomIsStrippedIfOneEverAppears() {
        // 现在的源文件没有 BOM，但换一台机器编辑就可能有——不能让它变成一个方块。
        val withBom = "﻿你好\n世界".toByteArray(Charsets.UTF_8)
        assertEquals("你好\n世界", DeveloperMessageText.decode(withBom))
    }
}
