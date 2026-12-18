package com.atom.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    StatusScreen(statusText(isListening = false))
                }
            }
        }
    }
}

@Composable
fun StatusScreen(text: String) {
    Text(text = text)
}

/** Pure so it can be unit-tested without a device or emulator. */
fun statusText(isListening: Boolean): String =
    if (isListening) "Atom is listening" else "Atom is idle"
