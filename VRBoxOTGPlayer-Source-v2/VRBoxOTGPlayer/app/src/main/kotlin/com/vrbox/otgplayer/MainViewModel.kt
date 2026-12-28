package com.vrbox.otgplayer

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import com.vrbox.otgplayer.data.SettingsRepository
import com.vrbox.otgplayer.remote.PlayerStatusSnapshot
import com.vrbox.otgplayer.remote.RemoteCommandListener
import com.vrbox.otgplayer.remote.VrRemoteClient
import com.vrbox.otgplayer.sensor.SmartVrSensorManager

data class VideoItem(val uri: Uri, val title: String)

class MainViewModel(application: Application) : AndroidViewModel(application), RemoteCommandListener {
    val settings = SettingsRepository(application)
    val sensors = SmartVrSensorManager(application, settings)

    /** Video yang sedang dibuka; null berarti layar beranda. */
    var video by mutableStateOf<VideoItem?>(null)
        private set

    var remoteState by mutableStateOf("idle")
    var remoteCurrentTimeSec by mutableStateOf(0.0)
    var remoteDurationSec by mutableStateOf(0.0)

    val remote = VrRemoteClient(
        context = application,
        statusProvider = {
            PlayerStatusSnapshot(
                sensorSource = sensors.telemetry.value.source.label,
                playbackState = remoteState,
                currentTimeSec = remoteCurrentTimeSec,
                durationSec = remoteDurationSec,
                currentVideo = video?.title.orEmpty(),
            )
        },
        listener = this,
    )

    override fun onPlay(positionSec: Double?) {
        remoteState = "playing"
        if (positionSec != null) remoteCurrentTimeSec = positionSec
    }

    override fun onPause() {
        remoteState = "paused"
    }

    override fun onStop() {
        remoteState = "stopped"
        closeVideo()
    }

    override fun onSeek(positionSec: Double) {
        remoteCurrentTimeSec = positionSec
    }

    override fun onLoadLocalFile(filename: String, autoPlay: Boolean) {
        // Memerlukan nama file di folder Downloads/Movies atau URI lokal yang sudah disimpan.
        if (autoPlay) remoteState = "playing"
    }

    override fun onLoadUrl(url: String, autoPlay: Boolean) {
        openUrl(url)
        if (autoPlay) remoteState = "playing"
    }

    override fun onRecenter() {
        sensors.calibrate()
    }

    fun openLocal(uri: Uri) {
        val resolver = getApplication<Application>().contentResolver
        // Tidak semua penyedia file mendukung izin permanen; izin sementara cukup untuk sesi ini.
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
        val name = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        video = VideoItem(uri, name ?: "Video VR")
    }

    /** Mengembalikan pesan kesalahan, atau null bila video dibuka. */
    fun openUrl(input: String): String? {
        val text = input.trim()
        if (text.isEmpty()) return "Masukkan alamat video lebih dulu."
        val uri = (if ("://" in text) text else "https://$text").toUri()
        val host = uri.host?.lowercase().orEmpty()
        return when {
            uri.scheme?.lowercase() !in setOf("http", "https") || '.' !in host && host != "localhost" ->
                "Alamat harus berupa URL http atau https."
            host == "youtu.be" || host == "youtube.com" || host.endsWith(".youtube.com") ->
                "Tautan YouTube tidak bisa diputar langsung. Pakai URL yang menuju file .mp4."
            else -> {
                video = VideoItem(uri, uri.lastPathSegment ?: host)
                null
            }
        }
    }

    fun closeVideo() {
        video = null
    }

    override fun onCleared() {
        remote.disconnect()
        sensors.release()
    }
}
