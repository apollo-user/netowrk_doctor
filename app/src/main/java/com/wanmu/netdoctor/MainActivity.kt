package com.wanmu.netdoctor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.wanmu.netdoctor.ui.AppShell
import com.wanmu.netdoctor.ui.NetDoctorTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            NetDoctorTheme(dark = true) {
                AppShell()
            }
        }
    }
}
