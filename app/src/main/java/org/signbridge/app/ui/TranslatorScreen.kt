@file:OptIn(ExperimentalMaterial3Api::class)

package org.signbridge.app.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.signbridge.app.R
import org.signbridge.app.content.CatalogIssue
import org.signbridge.app.content.CatalogSnapshot
import org.signbridge.app.content.CatalogSourceKind
import org.signbridge.app.content.CatalogState
import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.media.MediaResolution
import org.signbridge.app.speech.ModeReason
import org.signbridge.app.speech.RecognitionMode
import org.signbridge.app.speech.SpeechLanguage
import org.signbridge.app.text.TextScript
import org.signbridge.app.text.TextScripts
import org.signbridge.app.translation.OutcomeItem
import org.signbridge.app.translation.Suggestion
import org.signbridge.app.translation.SuggestionKind
import org.signbridge.app.translation.SupportedSentences
import org.signbridge.app.translation.TranslationOutcome
import org.signbridge.app.translation.Verdict
import org.signbridge.app.ui.theme.TranscriptTextStyle

@Composable
fun TranslatorScreen(
    vm: TranslatorViewModel,
    onSaveAsMemo: (String) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val playback by vm.player.state.collectAsStateWithLifecycle()
    val surfacePlayer by vm.player.surfacePlayer.collectAsStateWithLifecycle()

    // Microphone and decoder are released whenever the activity is not visible.
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { vm.onAppBackgrounded() }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { vm.onAppForegrounded() }

    val context = LocalContext.current
    val activity = LocalActivity.current
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            vm.startListening()
        } else {
            val canAskAgain = activity?.shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO) == true
            vm.onPermissionDenied(permanently = !canAskAgain)
        }
    }

    val onMicClick: () -> Unit = {
        when {
            state.mic.isActive -> vm.finishListening()
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
                PackageManager.PERMISSION_GRANTED -> vm.startListening()
            else -> permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    // Translating or playing closes the on-screen keyboard so the result and video aren't covered.
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    val dismissKeyboard: () -> Unit = {
        focusManager.clearFocus()
        keyboard?.hide()
    }
    // Choosing a supported sentence closes the keyboard and shows the field it was put into.
    val scope = rememberCoroutineScope()
    val transcriptInView = remember { BringIntoViewRequester() }
    val useChosenText: (String) -> Unit = { text ->
        dismissKeyboard()
        vm.useText(text)
        scope.launch { transcriptInView.bringIntoView() }
    }
    val openAppSettings: () -> Unit = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    Scaffold(
        topBar = { AppTopBar(stringResource(R.string.screen_title)) },
        bottomBar = bottomBar,
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                // The bottom bar's space already counts toward the keyboard; don't add it twice.
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            ScopeNotice()
            MicSection(
                state = state,
                onMicClick = onMicClick,
                onCancel = vm::cancelListening,
                onSelectLanguage = vm::selectLanguage,
                onRetry = { vm.dismissMicError(); onMicClick() },
                onDismissError = vm::dismissMicError,
                onOpenSettings = openAppSettings,
            )
            TranscriptSection(
                modifier = Modifier.bringIntoViewRequester(transcriptInView),
                state = state,
                onTextChange = vm::onTranscriptChange,
                onClear = vm::clearTranscript,
                onAlternative = vm::useText,
                onUndo = vm::undoReplace,
                onTranslateToArabic = { dismissKeyboard(); vm.translateToArabic() },
                onTranslate = { dismissKeyboard(); vm.translate() },
                onSaveAsMemo = { onSaveAsMemo(state.transcript) },
            )
            // New results and newly started clips are scrolled into view, so nothing happens off-screen.
            val resultInView = remember { BringIntoViewRequester() }
            LaunchedEffect(state.outcome) { if (state.outcome != null) resultInView.bringIntoView() }
            state.outcome?.let { outcome ->
                ResultSection(
                    modifier = Modifier.bringIntoViewRequester(resultInView),
                    outcome = outcome,
                    stale = state.outcomeIsStale,
                    playingItem = state.playingItem,
                    suggestions = state.suggestions,
                    onPlayItem = { index -> dismissKeyboard(); vm.playItem(index) },
                    onUseSuggestion = useChosenText,
                )
            }
            var fullscreen by rememberSaveable { mutableStateOf(false) }
            val playingItem = state.playingItem?.let { state.outcome?.items?.getOrNull(it) }
            VideoSection(
                item = playingItem,
                fullscreen = fullscreen,
                onFullscreen = { fullscreen = true },
                playback = playback,
                player = surfacePlayer,
                speeds = vm.player.supportedSpeeds,
                onTogglePlay = vm.player::togglePlayPause,
                onReplay = vm.player::replay,
                onSpeed = vm.player::setSpeed,
            )
            if (fullscreen && playingItem != null && playback.hasMedia) {
                FullscreenVideo(
                    item = playingItem,
                    playback = playback,
                    player = surfacePlayer,
                    speeds = vm.player.supportedSpeeds,
                    onTogglePlay = vm.player::togglePlayPause,
                    onReplay = vm.player::replay,
                    onSpeed = vm.player::setSpeed,
                    onClose = { fullscreen = false },
                )
                // An ended clip has no frame to draw on the new surface: show its first frame, paused.
                LaunchedEffect(Unit) { if (playback.ended) vm.player.rewind() }
            } else if (fullscreen) {
                LaunchedEffect(Unit) { fullscreen = false }
            }
            val verdict = state.outcome?.verdict
            CatalogSection(
                catalog = state.catalog,
                expandRequest = state.outcome.takeIf { verdict == Verdict.UNSUPPORTED || verdict == Verdict.PARTIAL },
                onPickPhrase = useChosenText,
                onReload = vm::reloadCatalog,
            )
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
fun AppTopBar(title: String, navigationIcon: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, style = MaterialTheme.typography.titleLarge) },
        navigationIcon = navigationIcon,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            titleContentColor = MaterialTheme.colorScheme.primary,
        ),
    )
}

/** One-line scope statement; the full notice is one tap away instead of filling the first screen. */
@Composable
private fun ScopeNotice() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    SectionCard(
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(painterResource(R.drawable.ic_info), contentDescription = null, modifier = Modifier.padding(top = 2.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.notice_title), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.notice_short), style = MaterialTheme.typography.bodySmall)
            }
        }
        if (expanded) {
            Text(stringResource(R.string.notice_body), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.notice_ssl), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.notice_no_videos), style = MaterialTheme.typography.bodySmall)
        }
        ExpandToggle(
            stringResource(if (expanded) R.string.show_less else R.string.show_more),
            expanded,
            { expanded = !expanded },
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
    }
}

@Composable
private fun MicSection(
    state: TranslatorUiState,
    onMicClick: () -> Unit,
    onCancel: () -> Unit,
    onSelectLanguage: (SpeechLanguage) -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val mic = state.mic
    SectionCard {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.speechAvailable) {
                LanguageSelector(state, onSelectLanguage)
            }
            val containerColor = when {
                !state.speechAvailable -> MaterialTheme.colorScheme.surfaceContainerHighest
                mic.isActive -> MaterialTheme.colorScheme.error
                else -> MaterialTheme.colorScheme.primary
            }
            Box(contentAlignment = Alignment.Center, modifier = Modifier.size(120.dp)) {
                // Quiet ring: mint when idle, red while listening. No pulsing animation.
                Box(
                    Modifier
                        .size(120.dp)
                        .clip(CircleShape)
                        .background(
                            if (mic.isActive) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.primaryContainer,
                        ),
                )
                FilledIconButton(
                    onClick = onMicClick,
                    enabled = state.speechAvailable,
                    modifier = Modifier.size(96.dp),
                    colors = IconButtonDefaults.filledIconButtonColors(containerColor = containerColor),
                ) {
                    val (icon, description) = when {
                        !state.speechAvailable -> R.drawable.ic_mic_off to R.string.mic_cd_unavailable
                        mic.isActive -> R.drawable.ic_stop to R.string.mic_cd_stop
                        else -> R.drawable.ic_mic to R.string.mic_cd_start
                    }
                    Icon(painterResource(icon), contentDescription = stringResource(description), modifier = Modifier.size(44.dp))
                }
                if (mic is MicState.Starting || mic is MicState.Processing) {
                    CircularProgressIndicator(modifier = Modifier.size(112.dp), strokeWidth = 4.dp)
                }
            }

            val status = when (mic) {
                MicState.Idle -> stringResource(if (state.speechAvailable) R.string.mic_idle else R.string.err_no_recognizer)
                MicState.Starting -> stringResource(R.string.mic_starting)
                is MicState.Listening ->
                    stringResource(if (mic.heardSpeech) R.string.mic_listening_speech else R.string.mic_listening)
                MicState.Processing -> stringResource(R.string.mic_processing)
                is MicState.Error -> stringResource(mic.problem.messageRes())
            }
            val isError = mic is MicState.Error
            Text(
                text = status,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = if (isError) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isError) MaterialTheme.colorScheme.onErrorContainer else MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .then(
                        if (isError) {
                            Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.small)
                                .background(MaterialTheme.colorScheme.errorContainer)
                                .padding(12.dp)
                        } else {
                            Modifier
                        },
                    )
                    .semantics { liveRegion = LiveRegionMode.Polite },
            )

            if (mic is MicState.Listening) {
                LinearProgressIndicator(
                    progress = { mic.level },
                    modifier = Modifier.width(180.dp).height(6.dp).clip(CircleShape),
                )
            }
            if (mic.isActive) {
                TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel_listening)) }
            }
            if (mic is MicState.Error) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (mic.problem) {
                        MicProblem.PERMISSION_PERMANENTLY_DENIED ->
                            OutlinedButton(onClick = onOpenSettings) { Text(stringResource(R.string.open_settings)) }
                        MicProblem.NO_RECOGNIZER -> Unit
                        else -> OutlinedButton(onClick = onRetry) { Text(stringResource(R.string.retry)) }
                    }
                    TextButton(onClick = onDismissError) { Text(stringResource(R.string.dismiss)) }
                }
            }

            languageNoteRes(state)?.let { note ->
                Text(
                    text = stringResource(note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }

            state.recognitionMode?.let { mode ->
                Text(
                    text = recognitionModeText(mode, state.modeReason),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Auto (when the device supports it), Arabic, English. Locked while recording. */
@Composable
private fun LanguageSelector(state: TranslatorUiState, onSelect: (SpeechLanguage) -> Unit) {
    val options = SpeechLanguage.entries.filter { it != SpeechLanguage.AUTO || state.autoDetectSupported }
    val label = stringResource(R.string.language_label)
    SingleChoiceSegmentedButtonRow(
        Modifier
            .fillMaxWidth()
            .semantics { contentDescription = label },
    ) {
        options.forEachIndexed { index, language ->
            SegmentedButton(
                selected = state.language == language,
                onClick = { onSelect(language) },
                enabled = !state.mic.isActive,
                shape = SegmentedButtonDefaults.itemShape(index, options.size),
                icon = {},
                modifier = Modifier.heightIn(min = 48.dp),
            ) {
                Text(stringResource(language.labelRes()))
            }
        }
    }
}

private fun SpeechLanguage.labelRes(): Int = when (this) {
    SpeechLanguage.AUTO -> R.string.language_auto
    SpeechLanguage.ARABIC -> R.string.language_arabic
    SpeechLanguage.ENGLISH -> R.string.language_english
}

private fun languageNoteRes(state: TranslatorUiState): Int? = when {
    !state.speechAvailable -> null
    state.language == SpeechLanguage.ENGLISH -> R.string.language_note_english
    state.language != SpeechLanguage.AUTO -> null
    state.mic is MicState.Idle && state.heardLanguage == SpeechLanguage.ARABIC -> R.string.language_heard_arabic
    state.mic is MicState.Idle && state.heardLanguage == SpeechLanguage.ENGLISH -> R.string.language_heard_english
    else -> R.string.language_note_auto
}

@Composable
private fun recognitionModeText(mode: RecognitionMode, reason: ModeReason?): String {
    if (mode == RecognitionMode.ON_DEVICE) {
        return stringResource(
            if (reason == ModeReason.ON_DEVICE_UNVERIFIED) R.string.mode_on_device_unverified else R.string.mode_on_device,
        )
    }
    val why = when (reason) {
        ModeReason.ON_DEVICE_LANGUAGE_NOT_INSTALLED -> stringResource(R.string.mode_reason_not_installed)
        ModeReason.ON_DEVICE_LANGUAGE_UNSUPPORTED -> stringResource(R.string.mode_reason_unsupported)
        ModeReason.ON_DEVICE_FAILED -> stringResource(R.string.mode_reason_failed)
        ModeReason.NO_ON_DEVICE_RECOGNIZER -> stringResource(R.string.mode_reason_none)
        else -> null
    }
    val base = stringResource(R.string.mode_system)
    return if (why == null) base else "$why $base"
}

private fun MicProblem.messageRes(): Int = when (this) {
    MicProblem.PERMISSION_DENIED -> R.string.err_permission_denied
    MicProblem.PERMISSION_PERMANENTLY_DENIED -> R.string.err_permission_permanent
    MicProblem.NO_RECOGNIZER -> R.string.err_no_recognizer
    MicProblem.NO_MATCH -> R.string.err_no_match
    MicProblem.SPEECH_TIMEOUT -> R.string.err_timeout
    MicProblem.NETWORK -> R.string.err_network
    MicProblem.AUDIO -> R.string.err_audio
    MicProblem.BUSY -> R.string.err_busy
    MicProblem.LANGUAGE_UNAVAILABLE -> R.string.err_language
    MicProblem.SERVER -> R.string.err_server
    MicProblem.UNKNOWN -> R.string.err_unknown
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TranscriptSection(
    modifier: Modifier,
    state: TranslatorUiState,
    onTextChange: (String) -> Unit,
    onClear: () -> Unit,
    onAlternative: (String) -> Unit,
    onUndo: () -> Unit,
    onTranslateToArabic: () -> Unit,
    onTranslate: () -> Unit,
    onSaveAsMemo: () -> Unit,
) {
    SectionCard(modifier.keepAboveKeyboard()) {
        SectionTitle(stringResource(R.string.transcript_title))
        if (state.mic.isActive && state.partialTranscript.isNotBlank()) {
            Text(
                stringResource(R.string.transcript_partial, state.partialTranscript),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        OutlinedTextField(
            value = state.transcript,
            onValueChange = onTextChange,
            readOnly = state.mic.isActive,
            label = { Text(stringResource(R.string.transcript_label)) },
            placeholder = { Text(stringResource(R.string.transcript_placeholder)) },
            trailingIcon = if (state.transcript.isNotEmpty() && !state.mic.isActive) {
                {
                    IconButton(onClick = onClear) {
                        Icon(painterResource(R.drawable.ic_clear), contentDescription = stringResource(R.string.clear_text))
                    }
                }
            } else {
                null
            },
            minLines = 3,
            textStyle = TranscriptTextStyle,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth(),
        )
        state.replacedText?.let { previous ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .padding(start = 12.dp),
            ) {
                Text(
                    stringResource(R.string.replaced_notice, previous),
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    modifier = Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                )
                TextButton(onClick = onUndo, enabled = !state.mic.isActive) { Text(stringResource(R.string.undo)) }
            }
        }
        if (state.alternatives.size > 1) {
            Text(stringResource(R.string.alternatives_title), style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.alternatives.forEach { alt ->
                    AssistChip(onClick = { onAlternative(alt) }, label = { Text(alt) })
                }
            }
        }
        state.machineTranslatedFrom?.let { english ->
            Text(
                stringResource(R.string.machine_translated_notice, english),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        if (state.toArabicAvailable && (state.canTranslateToArabic || state.isTranslatingToArabic)) {
            OutlinedButton(
                onClick = onTranslateToArabic,
                enabled = state.canTranslateToArabic,
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                if (state.isTranslatingToArabic) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.to_arabic_working))
                } else {
                    Icon(painterResource(R.drawable.ic_translate), contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.to_arabic))
                }
            }
        }
        state.toArabicProblem?.let { problem ->
            Text(
                stringResource(
                    when (problem) {
                        ToArabicProblem.MODEL_DOWNLOAD -> R.string.to_arabic_err_download
                        ToArabicProblem.FAILED -> R.string.to_arabic_err_failed
                    },
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
        Button(
            onClick = onTranslate,
            enabled = state.canTranslate,
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            if (state.isTranslating) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.translating))
            } else {
                Icon(painterResource(R.drawable.ic_translate), contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.translate), style = MaterialTheme.typography.titleMedium)
            }
        }
        OutlinedButton(
            onClick = onSaveAsMemo,
            enabled = state.transcript.isNotBlank() && !state.mic.isActive,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(painterResource(R.drawable.ic_save), contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.save_as_memo))
        }
    }
}

@Composable
private fun ResultSection(
    modifier: Modifier,
    outcome: TranslationOutcome,
    stale: Boolean,
    playingItem: Int?,
    suggestions: List<Suggestion>,
    onPlayItem: (Int) -> Unit,
    onUseSuggestion: (String) -> Unit,
) {
    val (container, content) = when (outcome.verdict) {
        Verdict.COMPLETE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        Verdict.UNSUPPORTED, Verdict.EMPTY ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLowest to MaterialTheme.colorScheme.onSurface
    }
    SectionCard(modifier = modifier, containerColor = container, contentColor = content) {
        Column(Modifier.semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle(stringResource(R.string.result_title))
            Text(stringResource(outcome.verdict.messageRes()), style = MaterialTheme.typography.bodyLarge)
            if (stale) {
                Text(stringResource(R.string.stale_result), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold)
            }
            outcome.result.unsupportedText.forEach { text ->
                Text(stringResource(R.string.unsupported_label, text), style = MaterialTheme.typography.bodyMedium)
            }
            if (TextScripts.of(outcome.result.input) == TextScript.LATIN) {
                Text(stringResource(R.string.result_arabic_only), style = MaterialTheme.typography.bodyMedium)
            }
        }
        outcome.items.forEachIndexed { index, item ->
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            OutcomeItemRow(item = item, isPlaying = playingItem == index, onPlay = { onPlayItem(index) })
        }
        if (!stale && (outcome.verdict == Verdict.UNSUPPORTED || outcome.verdict == Verdict.PARTIAL)) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SuggestionList(suggestions, onUseSuggestion)
        }
    }
}

/** Alternatives to choose from. Choosing one only fills the text field; nothing is translated or played. */
@Composable
private fun SuggestionList(suggestions: List<Suggestion>, onUse: (String) -> Unit) {
    if (suggestions.isEmpty()) {
        Text(stringResource(R.string.suggestions_none), style = MaterialTheme.typography.bodyMedium)
        return
    }
    Text(stringResource(R.string.suggestions_title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    suggestions.forEach { (entry, kind) ->
        val description = stringResource(R.string.suggestion_use_cd, entry.phraseAr)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(entry.phraseAr, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Text(
                stringResource(if (kind == SuggestionKind.SPELLING_VARIANT) R.string.suggestion_spelling else R.string.suggestion_shared),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(entry.reviewStatus.labelRes()),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalButton(
                    onClick = { onUse(entry.phraseAr) },
                    modifier = Modifier.semantics { contentDescription = description },
                ) { Text(stringResource(R.string.suggestion_use)) }
            }
        }
    }
}

@Composable
private fun OutcomeItemRow(item: OutcomeItem, isPlaying: Boolean, onPlay: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(item.phraseAr, style = MaterialTheme.typography.titleLarge)
        if (item.viaAlias) {
            Text(stringResource(R.string.item_matched_alias, item.spokenText), style = MaterialTheme.typography.bodySmall)
        }
        Text(mediaStatusText(item.media), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        val preview = item.media as? MediaResolution.EducationalPreview
        val idLine = if (preview != null) {
            stringResource(R.string.preview_source_short, ltr(preview.source.dataset), ltr(preview.source.sampleId))
        } else {
            stringResource(R.string.item_id, ltr(item.contentId)) + if (item.isDemo) " · " + stringResource(R.string.demo_badge) else ""
        }
        Text(idLine, style = MaterialTheme.typography.labelSmall)
        if (item.media.playableUri != null) {
            val description = stringResource(R.string.play_item_cd, item.phraseAr)
            Button(
                onClick = onPlay,
                enabled = !isPlaying,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.heightIn(min = 48.dp).semantics { contentDescription = description },
            ) {
                Icon(painterResource(R.drawable.ic_play), contentDescription = null, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(stringResource(if (isPlaying) R.string.now_showing else R.string.play_item))
            }
        }
    }
}

@Composable
private fun mediaStatusText(media: MediaResolution): String = when (media) {
    is MediaResolution.Ready -> stringResource(R.string.media_ready)
    is MediaResolution.PlaybackTestOnly -> stringResource(R.string.media_playback_test)
    is MediaResolution.EducationalPreview -> stringResource(R.string.media_educational_preview)
    MediaResolution.NotSupplied -> stringResource(R.string.media_not_supplied)
    is MediaResolution.FileMissing -> stringResource(R.string.media_missing, media.path)
    is MediaResolution.NotReviewed -> stringResource(R.string.media_not_reviewed)
}

private fun Verdict.messageRes(): Int = when (this) {
    Verdict.COMPLETE -> R.string.verdict_complete
    Verdict.PHRASE_WITHOUT_REVIEWED_SIGN -> R.string.verdict_no_video
    Verdict.PLAYBACK_TEST_ONLY -> R.string.verdict_playback_test
    Verdict.EDUCATIONAL_PREVIEW_ONLY -> R.string.verdict_educational_preview
    Verdict.MULTIPLE_PHRASES -> R.string.verdict_multiple
    Verdict.PARTIAL -> R.string.verdict_partial
    Verdict.UNSUPPORTED -> R.string.verdict_unsupported
    Verdict.EMPTY -> R.string.verdict_empty
}

@Composable
private fun CatalogSection(
    catalog: CatalogState,
    /** Each new non-null value (an unsupported outcome) opens the list. */
    expandRequest: Any?,
    onPickPhrase: (String) -> Unit,
    onReload: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(expandRequest) { if (expandRequest != null) expanded = true }
    SectionCard {
        when (catalog) {
            CatalogState.Loading -> Text(stringResource(R.string.catalog_loading))
            is CatalogState.Failed -> {
                Text(stringResource(R.string.catalog_failed), color = MaterialTheme.colorScheme.error)
                IssueList(catalog.issues)
            }
            is CatalogState.Ready -> {
                val snapshot = catalog.snapshot
                val visible = SupportedSentences.all(snapshot.entries)
                val shown = remember(snapshot, query) { SupportedSentences.search(snapshot.entries, query) }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable(role = Role.Button) { expanded = !expanded },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionTitle(stringResource(R.string.phrases_title, visible.size), Modifier.weight(1f))
                    Text(
                        stringResource(if (expanded) R.string.phrases_hide else R.string.phrases_show),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Icon(
                        painterResource(if (expanded) R.drawable.ic_expand_less else R.drawable.ic_expand_more),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
                CatalogInfoLine(snapshot)
                if (catalog.rejectedDeviceCatalog.isNotEmpty()) {
                    Text(stringResource(R.string.catalog_device_rejected), color = MaterialTheme.colorScheme.error)
                    IssueList(catalog.rejectedDeviceCatalog)
                }
                if (catalog.warnings.isNotEmpty()) {
                    Text(stringResource(R.string.catalog_warnings), style = MaterialTheme.typography.labelLarge)
                    IssueList(catalog.warnings)
                }
                if (expanded) {
                    Text(stringResource(R.string.phrases_hint), style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.phrases_search)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        trailingIcon = if (query.isNotEmpty()) {
                            {
                                IconButton(onClick = { query = "" }) {
                                    Icon(painterResource(R.drawable.ic_clear), contentDescription = stringResource(R.string.clear_search))
                                }
                            }
                        } else {
                            null
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (shown.isEmpty()) {
                        Text(stringResource(R.string.phrases_no_results), style = MaterialTheme.typography.bodyMedium)
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        shown.forEach { entry ->
                            val description = stringResource(R.string.suggestion_use_cd, entry.phraseAr)
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clip(MaterialTheme.shapes.medium)
                                    .border(BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant), MaterialTheme.shapes.medium)
                                    .clickable(role = Role.Button) { onPickPhrase(entry.phraseAr) }
                                    .semantics { contentDescription = description }
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                            ) {
                                Text(entry.phraseAr, style = MaterialTheme.typography.bodyLarge)
                                if (entry.aliases.isNotEmpty()) {
                                    Text(
                                        stringResource(R.string.aliases_label, entry.aliases.joinToString("، ")),
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                                Text(
                                    stringResource(entry.reviewStatus.labelRes()),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
        TextButton(onClick = onReload) { Text(stringResource(R.string.reload_catalog)) }
    }
}

@Composable
private fun CatalogInfoLine(snapshot: CatalogSnapshot) {
    val info = snapshot.info
    val source = stringResource(
        when (info.source) {
            CatalogSourceKind.BUNDLED_ASSETS -> R.string.source_bundled
            CatalogSourceKind.DEVICE_FOLDER -> R.string.source_device
        },
    )
    Text(
        stringResource(R.string.catalog_info, info.catalogVersion, source, info.signLanguageName.ifBlank { info.signLanguage }),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    if (info.source == CatalogSourceKind.BUNDLED_ASSETS) {
        Text(
            stringResource(R.string.catalog_bundled_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun IssueList(issues: List<CatalogIssue>) {
    issues.take(MAX_ISSUES_SHOWN).forEach { issue ->
        Text(
            (issue.entryId?.let { "[$it] " } ?: "") + issue.message,
            style = MaterialTheme.typography.bodySmall,
        )
    }
}

private fun ReviewStatus.labelRes(): Int = when (this) {
    ReviewStatus.APPROVED -> R.string.status_approved
    ReviewStatus.PENDING_REVIEW -> R.string.status_pending
    ReviewStatus.DEMO_PLACEHOLDER -> R.string.status_demo
    ReviewStatus.PLAYBACK_TEST -> R.string.status_playback_test
    ReviewStatus.EDUCATIONAL_PREVIEW -> R.string.status_educational_preview
    ReviewStatus.REJECTED -> R.string.status_rejected
}

private const val MAX_ISSUES_SHOWN = 10
