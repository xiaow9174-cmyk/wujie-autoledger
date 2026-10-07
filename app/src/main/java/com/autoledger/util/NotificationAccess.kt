package com.autoledger.util

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings

object NotificationAccess {

    private const val ENABLED_LISTENERS = "enabled_notification_listeners"

    /**
     * 是否已获得“通知使用权”。
     *
     * 系统把已授权的监听器以 "pkg/cls:pkg/cls" 的形式写进 Settings.Secure，
     * 这里只比较包名，避免不同 ROM 存储的类名格式差异造成误判。
     */
    fun isGranted(context: Context): Boolean {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, ENABLED_LISTENERS)
        }.getOrNull()
        if (enabled.isNullOrEmpty()) return false

        return enabled.split(':').any { entry ->
            runCatching { ComponentName.unflattenFromString(entry)?.packageName }
                .getOrNull() == context.packageName
        }
    }

    /**
     * 打开系统“通知使用权”设置页。
     * 部分 ROM 没有标准页面，依次尝试候选 Intent，全部失败时静默返回。
     */
    fun openSettings(context: Context) {
        val candidates = listOf(
            Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
                // 尝试下一个候选页面
            }
        }
    }
}
