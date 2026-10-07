package com.autoledger.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 自动记账权限状态机的纯逻辑测试。
 *
 * 这里**不碰 Android**：`NotificationListener` 与 `AccessibilityService` 的实际授权状态
 * 由 `NotificationAccess.isGranted` / `AccessibilityAccess.isServiceEnabled` 从
 * Settings.Secure 读，那两个调用没法在 JVM 上跑。所以把「已授权 / 未授权」当成输入，
 * 只验状态推导与引导分支——这也是唯一会出错的部分。
 *
 * 权限**只能来自系统实际状态**：任何把「用户点过开启」当作已开启的实现都会在这里露馅，
 * 因为函数签名里根本没有这类输入。
 */
class BookkeepingPermissionTest {

    // ── 四种组合 ──────────────────────────────────────────────

    /** Case 1：通知关、增强关 → 不可用。 */
    @Test
    fun bothPermissionsMissingIsIncomplete() {
        assertEquals(
            BookkeepingPermissionState.PERMISSION_INCOMPLETE,
            BookkeepingPermission.state(notificationGranted = false, accessibilityEnabled = false),
        )
    }

    /**
     * Case 2：通知关、增强开 → 仍然不可用。
     *
     * 这条最容易写错：增强识别的作用是**补通知里缺的信息**，通知本身读不到就无从补起，
     * 所以它单独开着也换不来可用状态。
     */
    @Test
    fun accessibilityAloneIsIncomplete() {
        assertEquals(
            BookkeepingPermissionState.PERMISSION_INCOMPLETE,
            BookkeepingPermission.state(notificationGranted = false, accessibilityEnabled = true),
        )
    }

    /** Case 3：通知开、增强关 → 权限未完整。 */
    @Test
    fun notificationOnlyIsIncomplete() {
        assertEquals(
            BookkeepingPermissionState.PERMISSION_INCOMPLETE,
            BookkeepingPermission.state(notificationGranted = true, accessibilityEnabled = false),
        )
    }

    /** Case 4：通知开、增强开 → 准备就绪。 */
    @Test
    fun bothPermissionsAreReady() {
        assertEquals(
            BookkeepingPermissionState.READY,
            BookkeepingPermission.state(notificationGranted = true, accessibilityEnabled = true),
        )
    }

    // ── 打开总开关时的引导 ────────────────────────────────────

    /** Case 5：任一权限缺失就拨总开关 → 保存用户意愿并引导授权，运行状态仍为权限未完整。 */
    @Test
    fun turningOnWithMissingPermissionAsksForPermissions() {
        assertEquals(
            AutoLedgerEnableGate.NEEDS_PERMISSIONS,
            BookkeepingPermission.enableGate(notificationGranted = false, accessibilityEnabled = false),
        )
        assertEquals(
            AutoLedgerEnableGate.NEEDS_PERMISSIONS,
            BookkeepingPermission.enableGate(notificationGranted = false, accessibilityEnabled = true),
        )
        assertEquals(
            AutoLedgerEnableGate.NEEDS_PERMISSIONS,
            BookkeepingPermission.enableGate(notificationGranted = true, accessibilityEnabled = false),
        )
    }

    @Test
    fun turningOnWithBothPermissionsNeverHints() {
        assertEquals(
            AutoLedgerEnableGate.ENABLE,
            BookkeepingPermission.enableGate(
                notificationGranted = true, accessibilityEnabled = true,
            ),
        )
    }

    // ── 「完成权限设置」按钮指向哪 ────────────────────────────

    @Test
    fun missingNotificationPointsAtNotificationSettingsFirst() {
        assertEquals(
            BookkeepingPermissionStep.NOTIFICATION,
            BookkeepingPermission.nextStep(notificationGranted = false, accessibilityEnabled = false),
        )
        assertEquals(
            "增强识别开着也不该顶掉通知权限——它是前置条件",
            BookkeepingPermissionStep.NOTIFICATION,
            BookkeepingPermission.nextStep(notificationGranted = false, accessibilityEnabled = true),
        )
    }

    @Test
    fun missingAccessibilityPointsAtAccessibilitySettings() {
        assertEquals(
            BookkeepingPermissionStep.ACCESSIBILITY,
            BookkeepingPermission.nextStep(notificationGranted = true, accessibilityEnabled = false),
        )
    }

    /** Case 8：两项都齐 → 没有下一步，按钮不显示。 */
    @Test
    fun noNextStepWhenBothPermissionsAreGranted() {
        assertNull(
            BookkeepingPermission.nextStep(notificationGranted = true, accessibilityEnabled = true),
        )
    }
}
