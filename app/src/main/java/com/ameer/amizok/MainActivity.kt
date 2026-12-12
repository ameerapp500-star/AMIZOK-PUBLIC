package com.ameer.amizok

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import com.ameer.amizok.ui.AmizokApp
import com.ameer.amizok.ui.theme.AmizokTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AmizokTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    AmizokApp()
                }
            }
        }
    }
}
