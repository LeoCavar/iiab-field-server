package com.iiab.offline

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.iiab.offline.ui.IiabApp
import com.iiab.offline.ui.IiabTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.statusBarColor = Color.parseColor("#09090B")
        window.navigationBarColor = Color.parseColor("#09090B")
        @Suppress("DEPRECATION")
        window.decorView.systemUiVisibility = 0

        val config = ConfigLoader.load(this)
        setContent {
            IiabTheme {
                IiabApp(config = config)
            }
        }
    }
}
