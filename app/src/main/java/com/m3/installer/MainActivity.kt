package com.m3.installer

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.m3.installer.ui.InstallerScreen
import com.m3.installer.ui.theme.M3InstallerTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            M3InstallerTheme {
                InstallerScreen()
            }
        }
    }
}
