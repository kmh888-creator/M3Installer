package com.m3.installer

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.m3.installer.installer.IncomingBus
import com.m3.installer.installer.IncomingIntent
import com.m3.installer.ui.InstallerScreen
import com.m3.installer.ui.theme.M3InstallerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // 从 MT 管理器 / 其他文件管理器“打开方式”进来时，先接住文件
        IncomingBus.publish(IncomingIntent.parse(this, intent))

        setContent {
            M3InstallerTheme {
                InstallerScreen()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        IncomingBus.publish(IncomingIntent.parse(this, intent))
    }
}
