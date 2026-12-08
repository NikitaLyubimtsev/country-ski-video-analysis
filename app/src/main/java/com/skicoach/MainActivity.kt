package com.skicoach

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.skicoach.ui.SkiCoachNavHost
import com.skicoach.ui.theme.SkiCoachTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SkiCoachTheme {
                SkiCoachNavHost()
            }
        }
    }
}
