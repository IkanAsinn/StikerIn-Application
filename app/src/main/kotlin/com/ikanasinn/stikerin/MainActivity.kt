package com.ikanasinn.stikerin

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dagger.hilt.android.AndroidEntryPoint
import com.ikanasinn.stikerin.core.designsystem.theme.StikerinTheme
import com.ikanasinn.stikerin.navigation.StikerinNavHost

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            StikerinTheme {
                StikerinNavHost()
            }
        }
    }
}
