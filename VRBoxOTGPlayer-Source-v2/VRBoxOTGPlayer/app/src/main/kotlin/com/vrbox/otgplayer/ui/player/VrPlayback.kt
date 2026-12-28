package com.vrbox.otgplayer.ui.player

import android.content.Context
import android.net.Uri
import android.view.Surface
import androidx.annotation.OptIn
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory

/** ExoPlayer beserta keadaan yang perlu diketahui UI. Hanya dipakai dari main thread. */
@Stable
@OptIn(UnstableApi::class)
class VrPlayback(context: Context, uri: Uri) : Player.Listener {

    var isBuffering by mutableStateOf(true)
        private set
    var hasEnded by mutableStateOf(false)
        private set
    var playWhenReady by mutableStateOf(true)
        private set
    var errorMessage by mutableStateOf<String?>(null)
        private set

    private var resumeOnStart = false

    private val player: ExoPlayer = ExoPlayer.Builder(
        context,
        // Bila decoder utama menolak resolusi 4K, coba decoder lain sebelum menyerah.
        DefaultRenderersFactory(context).setEnableDecoderFallback(true),
    )
        .setMediaSourceFactory(
            DefaultMediaSourceFactory(
                DefaultDataSource.Factory(
                    context,
                    DefaultHttpDataSource.Factory().setAllowCrossProtocolRedirects(true),
                ),
            ),
        )
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            /* handleAudioFocus = */ true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    val positionMs: Long get() = player.currentPosition
    val durationMs: Long get() = player.duration.takeIf { it != C.TIME_UNSET } ?: 0L

    init {
        player.addListener(this)
        player.setMediaItem(MediaItem.fromUri(uri))
        player.playWhenReady = true
        player.prepare()
    }

    fun attachSurface(surface: Surface) = player.setVideoSurface(surface)

    /** Mengembalikan true bila setelah ini video berputar. */
    fun togglePlay(): Boolean {
        when {
            player.playbackState == Player.STATE_ENDED -> {
                player.seekTo(0)
                player.play()
            }
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
        return player.playWhenReady
    }

    fun seekTo(positionMs: Long) = player.seekTo(positionMs)

    fun retry() {
        errorMessage = null
        player.prepare()
        player.play()
    }

    fun onHostStart() {
        if (resumeOnStart) player.play()
        resumeOnStart = false
    }

    fun onHostStop() {
        resumeOnStart = player.playWhenReady
        player.pause()
    }

    fun release() = player.release()

    override fun onPlaybackStateChanged(playbackState: Int) {
        isBuffering = playbackState == Player.STATE_BUFFERING
        hasEnded = playbackState == Player.STATE_ENDED
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        this.playWhenReady = playWhenReady
    }

    override fun onTracksChanged(tracks: Tracks) {
        // Tanpa ini, video dengan codec yang tidak didukung hanya terdengar suaranya di layar hitam.
        if (tracks.containsType(C.TRACK_TYPE_VIDEO) && !tracks.isTypeSupported(C.TRACK_TYPE_VIDEO, true)) {
            player.pause()
            errorMessage = UNSUPPORTED_VIDEO
        }
    }

    override fun onPlayerError(error: PlaybackException) {
        errorMessage = when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
            -> "Server video tidak bisa dihubungi. Periksa koneksi internet dan alamat URL."
            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "Server menolak permintaan video. Pastikan URL masih berlaku dan bisa dibuka tanpa login."
            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND,
            PlaybackException.ERROR_CODE_IO_NO_PERMISSION,
            -> "File video tidak bisa dibuka lagi. Kembali lalu pilih ulang filenya."
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
            -> "Isinya bukan video MP4 yang bisa diputar. Untuk URL, pakai tautan langsung ke file .mp4."
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            -> UNSUPPORTED_VIDEO
            else -> "Video gagal diputar (${error.errorCodeName})."
        }
    }

    private companion object {
        const val UNSUPPORTED_VIDEO =
            "HP ini tidak sanggup memutar resolusi atau codec video tersebut. Coba versi H.264 1080p atau 1440p."
    }
}
