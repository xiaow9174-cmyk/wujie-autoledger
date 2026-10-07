package com.autoledger.ui.common

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.autoledger.util.AccessibilityAccess

/**
 * 增强识别（无障碍）服务的授权状态。与 [rememberNotificationAccessGranted] 同一套模式：
 * 用户是在系统设置里手动授权的，本应用收不到回调，所以每次 ON_RESUME 重读一次
 * Settings.Secure——从系统设置返回时不刷新，用户就会看到「明明开了却还显示未授权」。
 */
@Composable
fun rememberAccessibilityEnabled(): State<Boolean> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val enabled = remember { mutableStateOf(AccessibilityAccess.isServiceEnabled(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                enabled.value = AccessibilityAccess.isServiceEnabled(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return enabled
}

@Composable
fun rememberOpenAccessibilitySettings(): () -> Unit {
    val context = LocalContext.current
    return remember(context) { { AccessibilityAccess.openAccessibilitySettings(context) } }
}
