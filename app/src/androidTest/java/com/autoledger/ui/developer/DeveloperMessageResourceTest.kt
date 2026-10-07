package com.autoledger.ui.developer

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * 打包后的正文在真机上读出来是不是还是原文。
 *
 * JVM 测试比对的是工作区里的文件，这一条走的是**真实 Android 资源系统**——
 * AAPT 打包、资源表、`openRawResource` 整条链路都可能改变字节，只有真机上读一遍才算数。
 */
@RunWith(AndroidJUnit4::class)
class DeveloperMessageResourceTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun rawResourceReadsBackWithoutMangling() {
        val text = DeveloperMessageText.read(context)

        assertTrue("正文不该是空的", text.length > 500)
        assertFalse("出现 U+FFFD 说明打包或解码路径破坏了中文", text.contains('�'))
        assertFalse("展示文本不该残留回车", text.contains('\r'))
        assertTrue("中文必须完好", text.any { it.code in 0x4E00..0x9FFF })
        assertFalse(text.contains("锟斤拷"))
        assertEquals("首字符来自原文第一句", '你', text.first())
        assertEquals("末字符来自原文结尾的右括号", '）', text.last())
    }

    @Test
    fun readingTwiceGivesTheSameText() {
        // 资源是只读的，没有缓存也不需要缓存：读多少次都该是同一份内容。
        assertEquals(DeveloperMessageText.read(context), DeveloperMessageText.read(context))
    }
}
