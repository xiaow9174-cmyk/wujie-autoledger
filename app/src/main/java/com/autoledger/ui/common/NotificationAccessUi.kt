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
import com.autoledger.util.NotificationAccess

/**
 * 通知使用权状态。用户是跳到系统设置页手动授权的，本应用收不到回调，
 * 所以在每次 ON_RESUME 时重新读一次 Settings.Secure。
 */
@Composable
fun rememberNotificationAccessGranted(): State<Boolean> {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val granted = remember { mutableStateOf(NotificationAccess.isGranted(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                granted.value = NotificationAccess.isGranted(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    return granted
}

@Composable
fun rememberOpenNotificationSettings(): () -> Unit {
    val context = LocalContext.current
    return remember(context) { { NotificationAccess.openSettings(context) } }
}
