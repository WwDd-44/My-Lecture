package org.signbridge.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import org.signbridge.app.playback.ExoSignPlayer
import org.signbridge.app.speech.AndroidSpeechRecognitionEngine
import org.signbridge.app.speech.SpeechLanguagePreference
import org.signbridge.app.translation.MlKitEnglishToArabicTranslator
import org.signbridge.app.ui.MemosScreen
import org.signbridge.app.ui.MemosViewModel
import org.signbridge.app.ui.TranslatorScreen
import org.signbridge.app.ui.TranslatorViewModel
import org.signbridge.app.ui.theme.SignBridgeTheme

class MainActivity : ComponentActivity() {

    private val viewModelFactory = viewModelFactory {
        initializer {
            val container = (application as SignBridgeApp).container
            val languagePreference = SpeechLanguagePreference(application)
            TranslatorViewModel(
                speech = AndroidSpeechRecognitionEngine(application),
                translation = container.translation,
                catalog = container.catalog,
                player = ExoSignPlayer(application),
                toArabic = MlKitEnglishToArabicTranslator(),
                initialLanguage = languagePreference.get(),
                onLanguageSelected = languagePreference::set,
            )
        }
        initializer {
            MemosViewModel((application as SignBridgeApp).container.memos)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            SignBridgeTheme {
                AppScreens(viewModelFactory)
            }
        }
    }
}

private enum class Screen { TRANSLATOR, MEMOS }

/** Two destinations, no navigation library: «الترجمة» and «مذكراتي». */
@Composable
private fun AppScreens(factory: ViewModelProvider.Factory) {
    val translator: TranslatorViewModel = viewModel(factory = factory)
    val memos: MemosViewModel = viewModel(factory = factory)
    var screen by rememberSaveable { mutableStateOf(Screen.TRANSLATOR) }

    val goTo: (Screen) -> Unit = { target ->
        if (target != screen) {
            if (screen == Screen.TRANSLATOR) translator.onLeaveScreen()
            screen = target
        }
    }
    val bottomBar: @Composable () -> Unit = {
        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest) {
            NavigationBarItem(
                selected = screen == Screen.TRANSLATOR,
                onClick = { goTo(Screen.TRANSLATOR) },
                icon = { Icon(painterResource(R.drawable.ic_translate), contentDescription = null) },
                label = { Text(stringResource(R.string.nav_translate)) },
            )
            NavigationBarItem(
                selected = screen == Screen.MEMOS,
                onClick = { goTo(Screen.MEMOS) },
                icon = { Icon(painterResource(R.drawable.ic_notes), contentDescription = null) },
                label = { Text(stringResource(R.string.nav_memos)) },
            )
        }
    }

    when (screen) {
        Screen.TRANSLATOR -> TranslatorScreen(
            vm = translator,
            onSaveAsMemo = { text ->
                memos.startNew(text)
                goTo(Screen.MEMOS)
            },
            bottomBar = bottomBar,
        )
        Screen.MEMOS -> MemosScreen(
            vm = memos,
            onBack = { goTo(Screen.TRANSLATOR) },
            onSendToTranslator = { body ->
                // A saved memo is closed; an unsaved draft stays open for when the user comes back.
                if (memos.state.value.draft?.dirty != true) memos.closeEditor()
                translator.useText(body)
                goTo(Screen.TRANSLATOR)
            },
            bottomBar = bottomBar,
        )
    }
}
