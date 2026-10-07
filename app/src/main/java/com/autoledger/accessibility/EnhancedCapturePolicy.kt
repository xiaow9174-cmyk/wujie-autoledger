package com.autoledger.accessibility

/**
 * AccessibilityService 只有在 Android 系统启用后才会收到事件，因此这里不再接受任何
 * App 内第二层启用状态。唯一业务闸门是用户是否仍希望使用自动记账。
 */
object EnhancedCapturePolicy {
    fun shouldProcessServiceEvent(autoLedgerEnabled: Boolean): Boolean = autoLedgerEnabled
}
