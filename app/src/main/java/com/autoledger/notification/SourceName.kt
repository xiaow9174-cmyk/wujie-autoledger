package com.autoledger.notification

import com.autoledger.data.repository.TransactionRepository

/**
 * 账单来源在界面上的显示名。
 *
 * 为什么需要这一层：账单里存的 `sourcePackage` 是技术标识（`com.tencent.mm`），
 * 把它直接显示给用户等于让用户读代码。但来源名**不能由界面自己维护一份映射**——
 * 那份映射会和 [PaymentParser.packages] 各自漂移，而漂移的表现是账单里冒出一个
 * 谁都不认得的来源。
 *
 * 规则：解析器认领的来源用解析器自己的 [PaymentParser.displayName]（微信 / 支付宝 / 银行），
 * 手动与导入这两种非通知来源在这里就地命名，**其余一律原样返回包名**——
 * 认不出来时如实显示技术标识，比编一个「其他」更难误导。
 */
object SourceName {

    /** 导入账单的来源前缀，见 `ImportRepository`。 */
    private const val IMPORT_PREFIX = "import:"

    const val MANUAL = "手动"
    const val IMPORT = "导入"

    private val registry by lazy { ParserRegistry.default() }

    /** 技术包名 → 可读来源名。 */
    fun of(sourcePackage: String): String = when {
        sourcePackage == TransactionRepository.MANUAL_SOURCE -> MANUAL
        sourcePackage.startsWith(IMPORT_PREFIX) -> IMPORT
        else -> registry.parserFor(sourcePackage)?.displayName ?: sourcePackage
    }

    /**
     * 导出用的来源名：导入账单保留原来源（`import:wechat` → `wechat`）。
     *
     * 与 [of] 分开是因为导出的 CSV 是给别的软件读的数据文件，
     * 「导入自哪里」比「导入」这两个字更有用。
     */
    fun forExport(sourcePackage: String): String =
        if (sourcePackage.startsWith(IMPORT_PREFIX)) {
            sourcePackage.removePrefix(IMPORT_PREFIX)
        } else {
            of(sourcePackage)
        }
}
