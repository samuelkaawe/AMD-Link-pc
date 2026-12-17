package com.amdlink.lan

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.amdlink.lan.ui.AppRoot
import com.amdlink.lan.ui.theme.AMDLinkTheme
import com.amdlink.lan.ui.theme.Brand

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AMDLinkTheme {
                Surface(modifier = Modifier.fillMaxSize(), color = Brand.Bg) {
                    AppRoot(vm)
                }
            }
        }
    }
}
