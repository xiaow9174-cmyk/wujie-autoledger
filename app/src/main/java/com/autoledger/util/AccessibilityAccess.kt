package com.autoledger.util

import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.autoledger.accessibility.EnhancedCaptureService

/** 增强识别（无障碍）服务的授权检测与跳转，与 [NotificationAccess] 同一套模式。 */
object AccessibilityAccess {

    fun isServiceEnabled(context: Context): Boolean {
        val enabled = runCatching {
            Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        }.getOrNull()
        if (enabled.isNullOrEmpty()) return false

        val expected = ComponentName(context, EnhancedCaptureService::class.java)
        return enabled.split(':').any { entry ->
            runCatching { ComponentName.unflattenFromString(entry) }.getOrNull() == expected
        }
    }

    /**
     * 打开系统的无障碍设置。
     *
     * 依次尝试：本服务的详情页 → 无障碍设置总列表 → 系统设置根页。
     *
     * **实测（API 34 模拟器）：详情页那一级必然失败。** 它要求签名级权限
     * `android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS`，普通应用拿不到，
     * 启动时抛 SecurityException（`Permission Denial: ... requires
     * android.permission.OPEN_ACCESSIBILITY_DETAILS_SETTINGS`）。所以**实际落地的是第二级**——
     * 无障碍设置总列表，用户在那里找到「误解记账」。详情页那一级保留是为了少数
     * 未加这道限制的 ROM，但不要以为它是常态；`SecurityException` 的捕获就是为它准备的，
     * 不是防御性冗余。
     *
     * **只跳转，不代替用户打开开关**：Android 不允许应用静默启用无障碍服务。
     * 这里不调用任何 ROM 私有页面。
     */
    fun openAccessibilitySettings(context: Context) {
        val serviceDetail = Intent(ACTION_ACCESSIBILITY_DETAILS_SETTINGS)
            .putExtra(
                Intent.EXTRA_COMPONENT_NAME,
                ComponentName(context, EnhancedCaptureService::class.java).flattenToString(),
            )
        val candidates = listOf(
            serviceDetail,
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            try {
                context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: ActivityNotFoundException) {
                // 尝试下一个候选页面
            } catch (_: SecurityException) {
                // 某些 ROM 上该页面存在但拒绝外部启动，同样退到下一级
            }
        }
    }

    /**
     * 本服务详情页的 action。
     *
     * 写成字面量而不是 `Settings.ACTION_ACCESSIBILITY_DETAILS_SETTINGS`：
     * 那个常量是隐藏 API，公开 SDK（android-34）的 android.jar 里没有，编译期取不到。
     * 它只是普通的 Intent action 字符串，公开启动系统设置页不涉及隐藏 API 调用。
     */
    private const val ACTION_ACCESSIBILITY_DETAILS_SETTINGS =
        "android.settings.ACCESSIBILITY_DETAILS_SETTINGS"
}
