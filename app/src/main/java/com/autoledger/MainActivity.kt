package com.autoledger

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.autoledger.ui.navigation.AutoLedgerNavHost
import com.autoledger.ui.theme.AutoLedgerTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            AutoLedgerTheme {
                AutoLedgerNavHost()
            }
        }
    }

    /**
     * 每次回到前台确认一次通知监听还在不在。
     *
     * 放在这里而不是后台轮询：用户打开应用是一个**天然的、免费的检查点**，
     * 而不定时的后台看门狗既费电又容易被 ROM 限制。检查本身有界且带依据，
     * 见 [AutoLedgerApp.ensureNotificationListenerBound]。
     */
    override fun onResume() {
        super.onResume()
        (application as? AutoLedgerApp)?.ensureNotificationListenerBound()
    }
}
