package com.autoledger.notification

import android.app.Notification
import android.os.Bundle
import android.os.Build
import android.service.notification.StatusBarNotification
import com.autoledger.data.model.NotificationData

/**
 * 把系统回调里的 [StatusBarNotification] 转成与 Android API 解耦的 [NotificationData]。
 *
 * 读取 extras 时对每个键单独做异常保护：跨进程 Parcelable 可能无法在本进程反序列化，
 * 一个坏键不应该让整条通知丢失。
 *
 * 这里只做**提取**，不做任何判断。诊断字段（flags / group / groupKey / channelId）同样只提取——
 * 「这条通知算不算聚合摘要」之类的判断留给调用方，提取层不持有业务意见。
 */
object NotificationExtractor {

    private const val MAX_EXTRA_ENTRIES = 40
    private const val MAX_EXTRA_VALUE_LENGTH = 300

    fun extract(sbn: StatusBarNotification): NotificationData {
        val extras = sbn.notification.extras
        return NotificationData(
            packageName = sbn.packageName,
            notificationKey = sbn.key.orEmpty(),
            notificationId = sbn.id,
            postTime = sbn.postTime,
            flags = sbn.notification.flags,
            group = sbn.notification.group,
            groupKey = sbn.groupKey,
            channelId = channelIdOf(sbn.notification),
            title = extras.text(Notification.EXTRA_TITLE),
            text = extras.text(Notification.EXTRA_TEXT),
            subText = extras.text(Notification.EXTRA_SUB_TEXT),
            bigText = extras.text(Notification.EXTRA_BIG_TEXT),
            summaryText = extras.text(Notification.EXTRA_SUMMARY_TEXT),
            infoText = extras.text(Notification.EXTRA_INFO_TEXT),
            template = extras.text(Notification.EXTRA_TEMPLATE),
            textLines = extras.textList(Notification.EXTRA_TEXT_LINES),
            ticker = sbn.notification.tickerText?.toString()?.trim()?.takeIf { it.isNotEmpty() },
            messages = extras.messagingTexts(),
            extras = extras.snapshot(),
        )
    }

    /** `Notification.getChannelId()` 是 API 26+，minSdk 也是 26，所以不需要版本分支。 */
    private fun channelIdOf(notification: Notification): String? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notification.channelId?.trim()?.takeIf { it.isNotEmpty() }
        } else {
            null
        }

    private fun Bundle.text(key: String): String? {
        val value = read(key) ?: return null
        val rendered = when (value) {
            is CharSequence -> value.toString()
            is Number, is Boolean -> value.toString()
            else -> return null
        }
        return rendered.trim().takeIf { it.isNotEmpty() }
    }

    private fun Bundle.textList(key: String): List<String> {
        val value = read(key) ?: return emptyList()
        val items: List<*> = when (value) {
            is Array<*> -> value.toList()
            is Iterable<*> -> value.toList()
            else -> return emptyList()
        }
        return items.mapNotNull { (it as? CharSequence)?.toString()?.trim()?.takeIf(String::isNotEmpty) }
    }

    /**
     * MessagingStyle 的每条消息正文。
     *
     * `EXTRA_MESSAGES` 是 Parcelable[]，每个元素是含正文与发送者的 Bundle。
     *
     * **内层键名不能假设。** 实测（API 34 模拟器）消息 Bundle 用的是 `text`，
     * 而不是 `Notification.EXTRA_TEXT`（`android.text`）——按后者读会一条都读不到，
     * 且失败是静默的（返回空列表），排查时只看到「通知没有正文」。
     * 所以按已知键逐个试，而不是写死一个。
     *
     * 跨进程反序列化失败很常见（元素类型不匹配、字段缺失），逐元素保护：
     * 一条坏消息不该让整条通知丢失，更不该让服务崩。
     */
    private fun Bundle.messagingTexts(): List<String> {
        val value = read(Notification.EXTRA_MESSAGES) ?: return emptyList()
        val items: List<*> = when (value) {
            is Array<*> -> value.toList()
            is Iterable<*> -> value.toList()
            else -> return emptyList()
        }
        return items.mapNotNull { item ->
            val bundle = item as? Bundle ?: return@mapNotNull null
            MESSAGE_TEXT_KEYS.firstNotNullOfOrNull { key -> bundle.text(key) }
        }
    }

    /**
     * 消息正文可能的键名，按可能性排序。
     *
     * `android.text` 是 Notification 的公开常量，但 MessagingStyle 打包消息时用的是 `text`；
     * 两个都试，避免跟着某个版本的实现细节走。
     */
    private val MESSAGE_TEXT_KEYS = listOf(Notification.EXTRA_TEXT, "text")

    /** 把 extras 里所有可读的简单类型键值对导出，仅用于本机调试。 */
    private fun Bundle.snapshot(): Map<String, String> {
        val result = LinkedHashMap<String, String>()
        for (key in keySet()) {
            if (result.size >= MAX_EXTRA_ENTRIES) break
            val value = read(key) ?: continue
            val rendered = when (value) {
                is CharSequence -> value.toString()
                is Number, is Boolean -> value.toString()
                is Array<*> -> value.joinToString(", ") { it?.toString().orEmpty() }
                is Iterable<*> -> value.joinToString(", ") { it?.toString().orEmpty() }
                else -> continue
            }.trim()
            if (rendered.isEmpty()) continue
            result[key] = rendered.take(MAX_EXTRA_VALUE_LENGTH)
        }
        return result
    }

    /**
     * Bundle.get 在 API 33 被标记为废弃（推荐用类型化 getter），但这里要遍历未知的 extras，
     * 无法预知类型；逐个类型试探反而更容易漏掉字段。跨进程反序列化失败时返回 null。
     */
    @Suppress("DEPRECATION")
    private fun Bundle.read(key: String): Any? = try {
        if (containsKey(key)) get(key) else null
    } catch (_: Exception) {
        null
    }
}
