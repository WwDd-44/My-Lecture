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
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import org.signbridge.app.R
import org.signbridge.app.content.CatalogIssue
import org.signbridge.app.content.CatalogSnapshot
import org.signbridge.app.content.CatalogSourceKind
import org.signbridge.app.content.CatalogState
import org.signbridge.app.content.ReviewStatus
import org.signbridge.app.media.MediaResolution
import org.signbridge.app.playback.PlaybackState
import org.signbridge.app.speech.ModeReason
import org.signbridge.app.speech.RecognitionMode
import org.signbridge.app.translation.OutcomeItem
import org.signbridge.app.translation.TranslationOutcome
import org.signbridge.app.translation.Verdict

@Composable
fun TranslatorScreen(viewModelFactory: ViewModelProvider.Factory) {
    val vm: TranslatorViewModel = viewModel(factory = viewModelFactory)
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
    val openAppSettings: () -> Unit = {
        context.startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.screen_title)) })
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            PrototypeNotice()
            MicSection(
                state = state,
                onMicClick = onMicClick,
                onCancel = vm::cancelListening,
                onRetry = { vm.dismissMicError(); onMicClick() },
                onDismissError = vm::dismissMicError,
                onOpenSettings = openAppSettings,
            )
            TranscriptSection(
                state = state,
                onTextChange = vm::onTranscriptChange,
                onClear = vm::clearTranscript,
                onAlternative = vm::onTranscriptChange,
            )
            Button(
                onClick = vm::translate,
                enabled = state.canTranslate,
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                if (state.isTranslating) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.translating))
                } else {
                    Text(stringResource(R.string.translate), style = MaterialTheme.typography.titleMedium)
                }
            }
            state.outcome?.let { outcome ->
                ResultSection(
                    outcome = outcome,
                    stale = state.outcomeIsStale,
                    playingItem = state.playingItem,
                    onPlayItem = vm::playItem,
                )
            }
            VideoSection(
                item = state.playingItem?.let { state.outcome?.items?.getOrNull(it) },
                playback = playback,
                player = surfacePlayer,
                speeds = vm.player.supportedSpeeds,
                onTogglePlay = vm.player::togglePlayPause,
                onReplay = vm.player::replay,
                onSpeed = vm.player::setSpeed,
            )
            CatalogSection(
                catalog = state.catalog,
                onPickPhrase = vm::onTranscriptChange,
                onReload = vm::reloadCatalog,
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PrototypeNotice() {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer,
            contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(R.string.notice_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(R.string.notice_body), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.notice_ssl), style = MaterialTheme.typography.bodySmall)
            Text(stringResource(R.string.notice_no_videos), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MicSection(
    state: TranslatorUiState,
    onMicClick: () -> Unit,
    onCancel: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val mic = state.mic
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
        val listening = mic is MicState.Listening
        val containerColor = when {
            !state.speechAvailable -> MaterialTheme.colorScheme.surfaceVariant
            mic.isActive -> MaterialTheme.colorScheme.error
            else -> MaterialTheme.colorScheme.primary
        }
        Box(contentAlignment = Alignment.Center) {
            FilledIconButton(
                onClick = onMicClick,
                enabled = state.speechAvailable,
                modifier = Modifier.size(112.dp),
                colors = IconButtonDefaults.filledIconButtonColors(containerColor = containerColor),
            ) {
                val (icon, description) = when {
                    !state.speechAvailable -> R.drawable.ic_mic_off to R.string.mic_cd_unavailable
                    mic.isActive -> R.drawable.ic_stop to R.string.mic_cd_stop
                    else -> R.drawable.ic_mic to R.string.mic_cd_start
                }
                Icon(painterResource(icon), contentDescription = stringResource(description), modifier = Modifier.size(52.dp))
            }
            if (mic is MicState.Starting || mic is MicState.Processing) {
                CircularProgressIndicator(modifier = Modifier.size(124.dp), strokeWidth = 4.dp)
            }
        }
        Spacer(Modifier.height(12.dp))

        val status = when (mic) {
            MicState.Idle -> stringResource(if (state.speechAvailable) R.string.mic_idle else R.string.err_no_recognizer)
            MicState.Starting -> stringResource(R.string.mic_starting)
            is MicState.Listening ->
                stringResource(if (mic.heardSpeech) R.string.mic_listening_speech else R.string.mic_listening)
            MicState.Processing -> stringResource(R.string.mic_processing)
            is MicState.Error -> stringResource(mic.problem.messageRes())
        }
        Text(
            text = status,
            style = MaterialTheme.typography.bodyLarge,
            color = if (mic is MicState.Error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )

        if (listening) {
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { (mic as MicState.Listening).level },
                modifier = Modifier.width(160.dp),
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

        state.recognitionMode?.let { mode ->
            Spacer(Modifier.height(4.dp))
            Text(
                text = recognitionModeText(mode, state.modeReason),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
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
    state: TranslatorUiState,
    onTextChange: (String) -> Unit,
    onClear: () -> Unit,
    onAlternative: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimatedVisibility(visible = state.mic.isActive && state.partialTranscript.isNotBlank()) {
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
            minLines = 2,
            textStyle = MaterialTheme.typography.titleMedium,
            modifier = Modifier.fillMaxWidth(),
        )
        if (state.alternatives.size > 1) {
            Text(stringResource(R.string.alternatives_title), style = MaterialTheme.typography.labelMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                state.alternatives.forEach { alt ->
                    AssistChip(onClick = { onAlternative(alt) }, label = { Text(alt) })
                }
            }
        }
    }
}

@Composable
private fun ResultSection(
    outcome: TranslationOutcome,
    stale: Boolean,
    playingItem: Int?,
    onPlayItem: (Int) -> Unit,
) {
    val (container, content) = when (outcome.verdict) {
        Verdict.COMPLETE -> MaterialTheme.colorScheme.primaryContainer to MaterialTheme.colorScheme.onPrimaryContainer
        Verdict.UNSUPPORTED, Verdict.EMPTY ->
            MaterialTheme.colorScheme.errorContainer to MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
    }
    Card(colors = CardDefaults.cardColors(containerColor = container, contentColor = content)) {
        Column(
            Modifier.padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite },
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                stringResource(R.string.result_title),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            Text(stringResource(outcome.verdict.messageRes()), style = MaterialTheme.typography.bodyLarge)
            if (stale) {
                Text(
                    stringResource(R.string.stale_result),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Bold,
                )
            }
            outcome.result.unsupportedText.forEach { text ->
                Text(stringResource(R.string.unsupported_label, text), style = MaterialTheme.typography.bodyMedium)
            }
            outcome.items.forEachIndexed { index, item ->
                HorizontalDivider()
                OutcomeItemRow(
                    item = item,
                    isPlaying = playingItem == index,
                    onPlay = { onPlayItem(index) },
                )
            }
        }
    }
}

@Composable
private fun OutcomeItemRow(item: OutcomeItem, isPlaying: Boolean, onPlay: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.phraseAr, style = MaterialTheme.typography.titleMedium)
            if (item.viaAlias) {
                Text(stringResource(R.string.item_matched_alias, item.spokenText), style = MaterialTheme.typography.bodySmall)
            }
            Text(mediaStatusText(item.media), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
            val idLine = stringResource(R.string.item_id, item.contentId) +
                if (item.isDemo) " · " + stringResource(R.string.demo_badge) else ""
            Text(idLine, style = MaterialTheme.typography.labelSmall)
        }
        if (item.media.playableUri != null) {
            OutlinedButton(onClick = onPlay, enabled = !isPlaying) {
                Text(stringResource(if (isPlaying) R.string.now_showing else R.string.play_item))
            }
        }
    }
}

@Composable
private fun mediaStatusText(media: MediaResolution): String = when (media) {
    is MediaResolution.Ready -> stringResource(R.string.media_ready)
    is MediaResolution.PlaybackTestOnly -> stringResource(R.string.media_playback_test)
    MediaResolution.NotSupplied -> stringResource(R.string.media_not_supplied)
    is MediaResolution.FileMissing -> stringResource(R.string.media_missing, media.path)
    is MediaResolution.NotReviewed -> stringResource(R.string.media_not_reviewed)
}

private fun Verdict.messageRes(): Int = when (this) {
    Verdict.COMPLETE -> R.string.verdict_complete
    Verdict.PHRASE_WITHOUT_REVIEWED_SIGN -> R.string.verdict_no_video
    Verdict.PLAYBACK_TEST_ONLY -> R.string.verdict_playback_test
    Verdict.MULTIPLE_PHRASES -> R.string.verdict_multiple
    Verdict.PARTIAL -> R.string.verdict_partial
    Verdict.UNSUPPORTED -> R.string.verdict_unsupported
    Verdict.EMPTY -> R.string.verdict_empty
}

@Composable
private fun VideoSection(
    item: OutcomeItem?,
    playback: PlaybackState,
    player: Player?,
    speeds: List<Float>,
    onTogglePlay: () -> Unit,
    onReplay: () -> Unit,
    onSpeed: (Float) -> Unit,
) {
    val showVideo = item != null && item.media.playableUri != null && playback.hasMedia
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            stringResource(R.string.video_title),
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() },
        )
        if (showVideo && item?.media is MediaResolution.PlaybackTestOnly) {
            Text(
                stringResource(R.string.playback_test_banner),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onError,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.error)
                    .padding(8.dp),
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(12.dp))
                .background(if (showVideo) Color.Black else MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            when {
                showVideo && player != null -> VideoSurface(player, Modifier.fillMaxSize())
                else -> Text(
                    stringResource(R.string.video_placeholder),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(16.dp),
                )
            }
            if (showVideo && playback.isBuffering) CircularProgressIndicator()
        }
        if (showVideo && playback.failed) {
            Text(stringResource(R.string.video_failed), color = MaterialTheme.colorScheme.error)
        }
        if (showVideo) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val playing = playback.playWhenReady && !playback.ended
                IconButton(onClick = onTogglePlay) {
                    Icon(
                        painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
                    )
                }
                IconButton(onClick = onReplay) {
                    Icon(painterResource(R.drawable.ic_replay), contentDescription = stringResource(R.string.cd_replay))
                }
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.speed_label), style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.width(8.dp))
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    speeds.forEachIndexed { index, speed ->
                        SegmentedButton(
                            selected = playback.speed == speed,
                            onClick = { onSpeed(speed) },
                            shape = SegmentedButtonDefaults.itemShape(index, speeds.size),
                            icon = {},
                        ) {
                            Text(stringResource(R.string.speed_value, formatSpeed(speed)))
                        }
                    }
                }
            }
        }
    }
}

private fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()

@Composable
private fun VideoSurface(player: Player, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx -> PlayerView(ctx).apply { useController = false } },
        update = { view -> view.player = player },
        onRelease = { view -> view.player = null },
        modifier = modifier,
    )
}

@Composable
private fun CatalogSection(
    catalog: CatalogState,
    onPickPhrase: (String) -> Unit,
    onReload: () -> Unit,
) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    Card {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            when (catalog) {
                CatalogState.Loading -> Text(stringResource(R.string.catalog_loading))
                is CatalogState.Failed -> {
                    Text(stringResource(R.string.catalog_failed), color = MaterialTheme.colorScheme.error)
                    IssueList(catalog.issues)
                }
                is CatalogState.Ready -> {
                    val snapshot = catalog.snapshot
                    val visible = snapshot.entries.filter { it.reviewStatus != ReviewStatus.REJECTED }
                    Row(
                        Modifier.fillMaxWidth().clickable { expanded = !expanded },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.phrases_title, visible.size),
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.weight(1f).semantics { heading() },
                        )
                        Text(
                            stringResource(if (expanded) R.string.phrases_hide else R.string.phrases_show),
                            color = MaterialTheme.colorScheme.primary,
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
                    AnimatedVisibility(visible = expanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(R.string.phrases_hint), style = MaterialTheme.typography.bodySmall)
                            visible.forEach { entry ->
                                Column(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { onPickPhrase(entry.phraseAr) }
                                        .padding(vertical = 8.dp, horizontal = 4.dp),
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
    ReviewStatus.REJECTED -> R.string.status_rejected
}

private const val MAX_ISSUES_SHOWN = 10
