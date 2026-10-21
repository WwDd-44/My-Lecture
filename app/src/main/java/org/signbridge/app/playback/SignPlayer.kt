package org.signbridge.app.playback

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class PlaybackState(
    val hasMedia: Boolean = false,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val isBuffering: Boolean = false,
    val ended: Boolean = false,
    val speed: Float = 1f,
    val failed: Boolean = false,
    /** Display width / height of the current video, or null until known. */
    val videoAspect: Float? = null,
)

/** Replaceable video playback. All methods must be called on the main thread. */
interface SignPlayer {
    val state: StateFlow<PlaybackState>

    /** Current Media3 player for the video surface, or null while released. */
    val surfacePlayer: StateFlow<Player?>

    val supportedSpeeds: List<Float>

    fun play(uri: String)
    fun togglePlayPause()
    fun replay()

    /** Goes back to the first frame without playing, e.g. so an ended clip is visible on a new surface. */
    fun rewind()
    fun setSpeed(speed: Float)
    fun pause()
    fun stop()

    /** Frees the decoder while the app is not visible, remembering the position. */
    fun releaseForBackground()

    /** Recreates the player paused at the remembered position. */
    fun restoreAfterBackground()

    fun release()
}

class ExoSignPlayer(context: Context) : SignPlayer {

    private val context = context.applicationContext

    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _surfacePlayer = MutableStateFlow<Player?>(null)
    override val surfacePlayer: StateFlow<Player?> = _surfacePlayer.asStateFlow()

    // Slower speeds help viewers follow handshapes; ExoPlayer supports these without pitch issues for silent clips.
    override val supportedSpeeds: List<Float> = listOf(0.5f, 0.75f, 1f)

    private var exo: ExoPlayer? = null
    private var currentUri: String? = null
    private var resumeAt: Pair<String, Long>? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = publish(player)

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            val aspect = if (videoSize.width > 0 && videoSize.height > 0) {
                videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            } else {
                null
            }
            _state.update { it.copy(videoAspect = aspect) }
        }

        override fun onPlayerError(error: PlaybackException) {
            _state.update { it.copy(failed = true, isPlaying = false, isBuffering = false) }
        }
    }

    private fun ensurePlayer(): ExoPlayer = exo ?: ExoPlayer.Builder(context).build().also { player ->
        player.addListener(listener)
        player.repeatMode = Player.REPEAT_MODE_OFF
        player.setPlaybackSpeed(_state.value.speed)
        exo = player
        _surfacePlayer.value = player
    }

    override fun play(uri: String) {
        val player = ensurePlayer()
        currentUri = uri
        resumeAt = null
        _state.update { PlaybackState(hasMedia = true, speed = it.speed) }
        player.setMediaItem(MediaItem.fromUri(uri))
        player.prepare()
        player.playWhenReady = true
    }

    override fun togglePlayPause() {
        val player = exo ?: return
        when {
            player.playbackState == Player.STATE_ENDED -> replay()
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }

    override fun replay() {
        val player = exo ?: return
        if (player.playbackState == Player.STATE_IDLE) {
            _state.update { it.copy(failed = false) }
            player.prepare()
        }
        player.seekTo(0)
        player.playWhenReady = true
    }

    override fun rewind() {
        val player = exo ?: return
        player.playWhenReady = false
        player.seekTo(0)
    }

    override fun setSpeed(speed: Float) {
        if (speed !in supportedSpeeds) return
        exo?.setPlaybackSpeed(speed)
        _state.update { it.copy(speed = speed) }
    }

    override fun pause() {
        exo?.pause()
    }

    override fun stop() {
        exo?.run {
            stop()
            clearMediaItems()
        }
        currentUri = null
        resumeAt = null
        _state.update { PlaybackState(speed = it.speed) }
    }

    override fun releaseForBackground() {
        val player = exo ?: return
        resumeAt = currentUri?.let { it to player.currentPosition }
        releasePlayer()
    }

    override fun restoreAfterBackground() {
        val (uri, position) = resumeAt ?: return
        resumeAt = null
        val player = ensurePlayer()
        currentUri = uri
        player.setMediaItem(MediaItem.fromUri(uri), position)
        player.prepare()
        player.playWhenReady = false
    }

    override fun release() {
        currentUri = null
        resumeAt = null
        releasePlayer()
    }

    private fun releasePlayer() {
        exo?.run {
            removeListener(listener)
            release()
        }
        exo = null
        _surfacePlayer.value = null
        _state.update { it.copy(isPlaying = false, isBuffering = false, playWhenReady = false) }
    }

    private fun publish(player: Player) {
        _state.update {
            it.copy(
                hasMedia = player.mediaItemCount > 0,
                isPlaying = player.isPlaying,
                playWhenReady = player.playWhenReady,
                isBuffering = player.playbackState == Player.STATE_BUFFERING,
                ended = player.playbackState == Player.STATE_ENDED,
                failed = player.playerError != null,
            )
        }
    }
}
