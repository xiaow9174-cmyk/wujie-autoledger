package com.autoledger.util

/** 自动记账的系统权限状态。两项权限都开启才是 [READY]。 */
enum class BookkeepingPermissionState { READY, PERMISSION_INCOMPLETE }

/** 用户还需要去开的下一项权限。两项都齐时为 `null`。 */
enum class BookkeepingPermissionStep { NOTIFICATION, ACCESSIBILITY }

/** 打开自动记账总开关时，两项基础权限缺一项都先去系统完成授权。 */
enum class AutoLedgerEnableGate { ENABLE, NEEDS_PERMISSIONS }

object BookkeepingPermission {

    fun state(
        notificationGranted: Boolean,
        accessibilityEnabled: Boolean,
    ): BookkeepingPermissionState = if (notificationGranted && accessibilityEnabled) {
        BookkeepingPermissionState.READY
    } else {
        BookkeepingPermissionState.PERMISSION_INCOMPLETE
    }

    /** 「完成权限设置」按钮该跳到哪。返回 `null` 表示两项都已完成，按钮不显示。 */
    fun nextStep(notificationGranted: Boolean, accessibilityEnabled: Boolean): BookkeepingPermissionStep? = when {
        !notificationGranted -> BookkeepingPermissionStep.NOTIFICATION
        !accessibilityEnabled -> BookkeepingPermissionStep.ACCESSIBILITY
        else -> null
    }

    fun enableGate(
        notificationGranted: Boolean,
        accessibilityEnabled: Boolean,
    ): AutoLedgerEnableGate = if (notificationGranted && accessibilityEnabled) {
        AutoLedgerEnableGate.ENABLE
    } else {
        AutoLedgerEnableGate.NEEDS_PERMISSIONS
    }
}
