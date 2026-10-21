package org.signbridge.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import org.signbridge.app.R
import org.signbridge.app.media.MediaResolution
import org.signbridge.app.playback.PlaybackState
import org.signbridge.app.translation.OutcomeItem

/**
 * The sign video card. The video box takes the clip's own aspect ratio and the player
 * scales to fit inside it, so the whole frame is shown: never cropped or stretched.
 * Controls sit below the video, never on top of the signer.
 */
@Composable
fun VideoSection(
    item: OutcomeItem?,
    fullscreen: Boolean,
    onFullscreen: () -> Unit,
    playback: PlaybackState,
    player: Player?,
    speeds: List<Float>,
    onTogglePlay: () -> Unit,
    onReplay: () -> Unit,
    onSpeed: (Float) -> Unit,
) {
    val showVideo = item != null && item.media.playableUri != null && playback.hasMedia
    val preview = item?.media as? MediaResolution.EducationalPreview
    // When a clip starts (and again once its real shape is known), scroll so the label,
    // the whole video and its controls are on screen together.
    val playerInView = remember { BringIntoViewRequester() }
    LaunchedEffect(item, playback.videoAspect) { if (item != null) playerInView.bringIntoView() }
    // Leave room for the bars, label and controls (which grow with the font size) so they
    // fit on screen together with the video, even on small phones.
    val density = LocalDensity.current
    val windowHeight = with(density) { LocalWindowInfo.current.containerSize.height.toDp() }
    val reserved = RESERVED_FIXED + RESERVED_TEXT * density.fontScale
    val maxVideoHeight = (windowHeight - reserved).coerceIn(MIN_VIDEO_HEIGHT, MAX_VIDEO_HEIGHT)
    SectionCard {
        SectionTitle(stringResource(R.string.video_title))
        if (showVideo && preview != null) {
            EducationalPreviewNotice(preview)
        }
        Column(Modifier.bringIntoViewRequester(playerInView), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (showVideo && item?.media is MediaResolution.PlaybackTestOnly) {
                Banner(
                    stringResource(R.string.playback_test_banner),
                    container = MaterialTheme.colorScheme.error,
                    content = MaterialTheme.colorScheme.onError,
                )
            }
            if (showVideo && preview != null) {
                // Kept right above the video so it stays visible while the clip plays.
                Banner(
                    stringResource(R.string.preview_banner),
                    container = MaterialTheme.colorScheme.tertiaryContainer,
                    content = MaterialTheme.colorScheme.onTertiaryContainer,
                )
            }
            val aspect = if (showVideo) playback.videoAspect ?: DEFAULT_ASPECT else DEFAULT_ASPECT
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(
                    modifier = Modifier
                        .heightIn(max = maxVideoHeight)
                        .aspectRatio(aspect.coerceIn(MIN_ASPECT, MAX_ASPECT))
                        .clip(MaterialTheme.shapes.medium)
                        .background(if (showVideo) Color.Black else MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        showVideo && fullscreen -> Text(
                            stringResource(R.string.video_in_fullscreen),
                            color = Color.White,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(16.dp),
                        )
                        showVideo && player != null -> VideoSurface(player, Modifier.fillMaxSize())
                        else -> Text(
                            stringResource(R.string.video_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                    if (showVideo && playback.isBuffering) CircularProgressIndicator()
                }
            }
            if (showVideo && playback.failed) {
                Text(stringResource(R.string.video_failed), color = MaterialTheme.colorScheme.error)
            }
            if (showVideo) {
                PlaybackControls(playback, speeds, onTogglePlay, onReplay, onSpeed, onFullscreen = onFullscreen)
            }
        }
    }
}

@Composable
private fun Banner(text: String, container: Color, content: Color) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.Bold,
        color = content,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .background(container)
            .padding(horizontal = 12.dp, vertical = 8.dp),
    )
}

/**
 * Play/pause, replay and larger view in one row; speed in a second row so every
 * target stays at least 48dp wide on small screens.
 */
@Composable
private fun PlaybackControls(
    playback: PlaybackState,
    speeds: List<Float>,
    onTogglePlay: () -> Unit,
    onReplay: () -> Unit,
    onSpeed: (Float) -> Unit,
    onFullscreen: (() -> Unit)? = null,
    onClose: (() -> Unit)? = null,
    dark: Boolean = false,
) {
    val tint = if (dark) Color.White else MaterialTheme.colorScheme.onSurface
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = if (dark) Color(0xFF1E2423) else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (dark) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val playing = playback.playWhenReady && !playback.ended
                FilledIconButton(onClick = onTogglePlay, modifier = Modifier.size(56.dp)) {
                    Icon(
                        painterResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play),
                        contentDescription = stringResource(if (playing) R.string.cd_pause else R.string.cd_play),
                    )
                }
                FilledTonalIconButton(
                    onClick = onReplay,
                    modifier = Modifier.size(48.dp),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = if (dark) Color(0xFF34403E) else MaterialTheme.colorScheme.surfaceContainerLowest,
                        contentColor = tint,
                    ),
                ) {
                    Icon(painterResource(R.drawable.ic_replay), contentDescription = stringResource(R.string.cd_replay))
                }
                Spacer(Modifier.weight(1f))
                val (icon, label, action) = when {
                    onFullscreen != null -> Triple(R.drawable.ic_fullscreen, R.string.cd_fullscreen, onFullscreen)
                    onClose != null -> Triple(R.drawable.ic_close, R.string.cd_close_fullscreen, onClose)
                    else -> Triple(null, null, null)
                }
                if (icon != null && label != null && action != null) {
                    FilledTonalIconButton(
                        onClick = action,
                        modifier = Modifier.size(48.dp),
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = if (dark) Color(0xFF34403E) else MaterialTheme.colorScheme.surfaceContainerLowest,
                            contentColor = tint,
                        ),
                    ) {
                        Icon(painterResource(icon), contentDescription = stringResource(label))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.speed_label), style = MaterialTheme.typography.labelLarge, color = tint)
                Spacer(Modifier.width(12.dp))
                SingleChoiceSegmentedButtonRow(Modifier.weight(1f)) {
                    speeds.forEachIndexed { index, speed ->
                        val label = stringResource(R.string.speed_value, formatSpeed(speed))
                        val description = stringResource(R.string.cd_speed, formatSpeed(speed))
                        SegmentedButton(
                            selected = playback.speed == speed,
                            onClick = { onSpeed(speed) },
                            shape = SegmentedButtonDefaults.itemShape(index, speeds.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = if (dark) Color(0xFFCDEFE6) else MaterialTheme.colorScheme.primary,
                                activeContentColor = if (dark) Color(0xFF00201C) else MaterialTheme.colorScheme.onPrimary,
                                inactiveContainerColor = Color.Transparent,
                                inactiveContentColor = tint,
                                activeBorderColor = tint,
                                inactiveBorderColor = tint,
                            ),
                            icon = {},
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .semantics { contentDescription = description },
                        ) {
                            Text(label)
                        }
                    }
                }
            }
        }
    }
}

/**
 * Larger view. The player keeps its default fit scaling, so the whole frame is shown
 * at its own aspect ratio (letterboxed on black); nothing is cropped or stretched.
 * The preview label stays on screen and the controls stay below the video.
 */
@Composable
fun FullscreenVideo(
    item: OutcomeItem,
    playback: PlaybackState,
    player: Player?,
    speeds: List<Float>,
    onTogglePlay: () -> Unit,
    onReplay: () -> Unit,
    onSpeed: (Float) -> Unit,
    onClose: () -> Unit,
) {
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .safeDrawingPadding()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (item.media) {
                is MediaResolution.EducationalPreview -> Banner(
                    stringResource(R.string.preview_banner),
                    container = Color(0xFFFFE8C2),
                    content = Color(0xFF2A1800),
                )
                is MediaResolution.PlaybackTestOnly -> Banner(
                    stringResource(R.string.playback_test_banner),
                    container = Color(0xFFB3261E),
                    content = Color.White,
                )
                else -> Unit
            }
            Text(item.phraseAr, style = MaterialTheme.typography.titleLarge, color = Color.White)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                if (player != null) VideoSurface(player, Modifier.fillMaxSize())
                if (playback.isBuffering) CircularProgressIndicator()
            }
            PlaybackControls(playback, speeds, onTogglePlay, onReplay, onSpeed, onClose = onClose, dark = true)
        }
    }
}

/**
 * Always visible: the short disclaimer (the "educational preview, not an approved
 * translation" label sits right above the video). Provenance, citation and the
 * frame-rate note are in an expandable details section.
 */
@Composable
private fun EducationalPreviewNotice(preview: MediaResolution.EducationalPreview) {
    val source = preview.source
    var expanded by rememberSaveable(source.sampleId) { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.onTertiaryContainer
    Column(
        Modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .padding(start = 12.dp, end = 12.dp, top = 10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            stringResource(R.string.preview_disclaimer_short),
            style = MaterialTheme.typography.bodySmall,
            color = color,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        ExpandToggle(stringResource(R.string.preview_details), expanded, { expanded = !expanded }, color = color)
        if (expanded) {
            Column(Modifier.padding(bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(stringResource(R.string.preview_disclaimer), style = MaterialTheme.typography.bodySmall, color = color)
                Text(
                    stringResource(R.string.preview_source_line, ltr(source.dataset), ltr(source.sampleId), source.originalText),
                    style = MaterialTheme.typography.bodySmall,
                    color = color,
                )
                preview.processing?.assumedFrameRate?.let { fps ->
                    Text(
                        stringResource(R.string.preview_frame_rate, ltr(formatSpeed(fps.toFloat()))),
                        style = MaterialTheme.typography.bodySmall,
                        color = color,
                    )
                }
                Text(
                    // Entirely Latin, so it is isolated as one unit to keep citation and DOI in order.
                    ltr("${source.citation} · ${source.doi ?: source.termsUrl}"),
                    style = MaterialTheme.typography.labelSmall,
                    color = color,
                )
            }
        }
    }
}

@Composable
private fun VideoSurface(player: Player, modifier: Modifier = Modifier) {
    AndroidView(
        factory = { ctx -> PlayerView(ctx).apply { useController = false } },
        update = { view -> view.player = player },
        onRelease = { view -> view.player = null },
        modifier = modifier,
    )
}

/**
 * Wraps Latin identifiers (sample IDs such as "00_0366", DOIs) in a left-to-right
 * isolate so the bidi algorithm cannot reorder their digits inside Arabic text.
 * Only display is affected; the stored strings are never modified.
 */
fun ltr(text: String): String = "\u2066$text\u2069"

fun formatSpeed(speed: Float): String =
    if (speed % 1f == 0f) speed.toInt().toString() else speed.toString()

private val MAX_VIDEO_HEIGHT = 520.dp
private val MIN_VIDEO_HEIGHT = 200.dp

/** Status, top and bottom bars, controls and margins: fixed part and the part that scales with text. */
private val RESERVED_FIXED = 300.dp
private val RESERVED_TEXT = 130.dp
private const val DEFAULT_ASPECT = 16f / 9f
private const val MIN_ASPECT = 9f / 21f
private const val MAX_ASPECT = 21f / 9f
