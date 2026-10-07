package com.autoledger.notification

import com.autoledger.data.model.NormalizedNotification
import com.autoledger.settings.AppSettings

/**
 * 一个支付来源的解析器。
 *
 * 输入是 [NormalizedNotification] 而不是 Android 的 `StatusBarNotification`：解析规则只关心文字，
 * 不关心通知是从哪个 API 拿到的，这样规则可以在 JVM 上直接测。
 *
 * 输出是 [ParseResult] 而不是「候选交易或 null」：见 [ParseResult] 的说明。
 */
interface PaymentParser {

    /** 稳定标识，会写进诊断日志与账单来源，**不要改名**。 */
    val id: String

    /**
     * 这个来源在界面上的可读名称（「微信」「支付宝」「银行」）。
     *
     * 定义在这里而不是让界面自己维护一份「包名 → 中文名」的映射：那份映射会与 [packages]
     * 各自漂移，而漂移的表现是账单里冒出一个用户不认得的来源名。
     * **日常界面显示它，技术包名只保留在诊断详情里**（见 `SourceName`）。
     */
    val displayName: String

    /** 规则版本。规则调整时递增，便于追溯旧账单是哪版解析出来的。 */
    val version: Int

    /**
     * 这个来源负责的全部包名。
     *
     * 监听服务的「读取哪些 App 通知」白名单直接由它派生——**不再单独维护第二份包名列表**：
     * 两份列表迟早不一致，而不一致的表现是「某个渠道永远不记账」，极难排查。
     */
    val packages: Set<String>

    /** 这个解析器是否处理该来源包名。默认实现按 [packages] 判断。 */
    fun handles(packageName: String): Boolean = packageName in packages

    /** 该来源在设置里的开关。总开关 [AppSettings.autoLedgerEnabled] 由调用方另外检查。 */
    fun isEnabled(settings: AppSettings): Boolean

    fun parse(notification: NormalizedNotification): ParseResult
}
