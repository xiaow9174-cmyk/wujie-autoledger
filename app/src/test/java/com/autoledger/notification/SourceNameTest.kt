package com.autoledger.notification

import com.autoledger.data.repository.TransactionRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 来源显示名。界面与导出共用同一份映射，所以这份测试锁的是「账单里不会出现包名」。
 */
class SourceNameTest {

    @Test
    fun knownSourcesGetReadableNames() {
        assertEquals("微信", SourceName.of("com.tencent.mm"))
        assertEquals("支付宝", SourceName.of("com.eg.android.AlipayGphone"))
        assertEquals("银行", SourceName.of("com.icbc"))
        assertEquals("手动", SourceName.of(TransactionRepository.MANUAL_SOURCE))
    }

    @Test
    fun everyRegisteredSourceHasALabelThatIsNotItsPackageName() {
        // 新增解析器时忘了填 displayName 会在这里变红——而不是等到账单里冒出一个包名。
        ParserRegistry.default().supportedPackages().forEach { packageName ->
            assertNotEquals(packageName, SourceName.of(packageName))
        }
    }

    @Test
    fun anUnknownPackageIsShownAsIsInsteadOfInventingALabel() {
        // 认不出来就如实显示技术标识：编一个「其他」会让用户以为系统知道这是谁。
        assertEquals("com.example.unknown", SourceName.of("com.example.unknown"))
    }

    @Test
    fun importedBillsKeepTheirOriginalSourceOnExport() {
        assertEquals("导入", SourceName.of("import:wechat"))
        assertEquals("wechat", SourceName.forExport("import:wechat"))
        assertEquals("微信", SourceName.forExport("com.tencent.mm"))
        assertTrue(SourceName.forExport("com.example.unknown").isNotEmpty())
    }
}
