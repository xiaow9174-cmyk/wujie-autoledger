package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification

/**
 * 按来源分派解析器。
 *
 * 加一个渠道只需要两件事：写一个 [PaymentParser] 实现，在这里注册。**不用改监听服务、
 * 不用改处理管线、不用在别的文件里加包名列表**——这正是把它抽出来的目的。
 *
 * 还没写解析器的来源会落到 [ParseResult.Unknown]，而不是被静默丢掉：那条通知仍需被记录、
 * 仍会出现在诊断里，只是不入账。
 */
class ParserRegistry(private val parsers: List<PaymentParser>) {

    fun parserFor(packageName: String): PaymentParser? =
        parsers.firstOrNull { it.handles(packageName) }

    /**
     * 所有已注册来源的包名。监听服务用它做「读取内容之前」的快速过滤——
     * **这份白名单从注册表派生**，加渠道时不需要改监听服务。
     */
    fun supportedPackages(): Set<String> = parsers.flatMap { it.packages }.toSet()

    fun parse(notification: NormalizedNotification): ParseResult {
        val packageName = notification.source.packageName
        val parser = parserFor(packageName)
            ?: return ParseResult.Unknown(
                parserId = REGISTRY_ID,
                parserVersion = REGISTRY_VERSION,
                reason = "来源 $packageName 还没有解析器；原文已保留，接入该渠道后可用于写规则",
            )
        return parser.parse(notification)
    }

    companion object {
        /** 当前支持的解析器。**加渠道在这里加一行。** */
        fun default(): ParserRegistry = ParserRegistry(
            listOf(WeChatParser(), AlipayParser(), BankPaymentParser()),
        )

        internal const val REGISTRY_ID = "registry"
        internal const val REGISTRY_VERSION = 1
    }
}
