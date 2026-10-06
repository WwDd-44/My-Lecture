package org.signbridge.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.signbridge.app.playback.ExoSignPlayer
import org.signbridge.app.speech.AndroidSpeechRecognitionEngine
import org.signbridge.app.ui.TranslatorScreen
import org.signbridge.app.ui.TranslatorViewModel
import org.signbridge.app.ui.theme.SignBridgeTheme

class MainActivity : ComponentActivity() {

    private val viewModelFactory = viewModelFactory {
        initializer {
            val container = (application as SignBridgeApp).container
            TranslatorViewModel(
                speech = AndroidSpeechRecognitionEngine(application),
                translation = container.translation,
                catalog = container.catalog,
                player = ExoSignPlayer(application),
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            SignBridgeTheme {
                TranslatorScreen(viewModelFactory = viewModelFactory)
            }
        }
    }
}
