package com.vrbox.otgplayer.remote

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class PlayerStatusSnapshot(
    val sensorSource: String,
    val playbackState: String, // "idle", "playing", "paused", "stopped"
    val currentTimeSec: Double,
    val durationSec: Double,
    val currentVideo: String = "",
)

interface RemoteCommandListener {
    fun onPlay(positionSec: Double?)
    fun onPause()
    fun onStop()
    fun onSeek(positionSec: Double)
    fun onLoadLocalFile(filename: String, autoPlay: Boolean)
    fun onLoadUrl(url: String, autoPlay: Boolean)
    fun onRecenter()
}

/**
 * WebSocket Client untuk menghubungkan VRBox OTG Player ke VRBox Controller (Windows).
 * Fitur:
 * - Auto-reconnect dengan jeda bertahap.
 * - WifiLock & WakeLock agar Wi-Fi tidak tertidur saat memutar video VR.
 * - Heartbeat otomatis (merespons `ping` dengan `pong`).
 * - Laporan `status_update` berkala setiap 1 detik.
 */
class VrRemoteClient(
    context: Context,
    private val statusProvider: () -> PlayerStatusSnapshot,
    private val listener: RemoteCommandListener,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val client = OkHttpClient.Builder()
        .pingInterval(15, TimeUnit.SECONDS)
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected.asStateFlow()

    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl.asStateFlow()

    private var webSocket: WebSocket? = null
    private var shouldReconnect = false
    private var statusJob: Job? = null
    private var reconnectJob: Job? = null

    private var wifiLock: WifiManager.WifiLock? = null
    private var wakeLock: PowerManager.WakeLock? = null

    private val deviceId: String = Settings.Secure.getString(
        appContext.contentResolver,
        Settings.Secure.ANDROID_ID,
    ) ?: "android-${Build.MODEL}"

    private val deviceName: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim()

    fun connect(wsUrl: String) {
        shouldReconnect = true
        _serverUrl.value = wsUrl
        acquireLocks()
        openSocket(wsUrl)
    }

    fun disconnect() {
        shouldReconnect = false
        reconnectJob?.cancel()
        statusJob?.cancel()
        webSocket?.close(1000, "User disconnected")
        webSocket = null
        _connected.value = false
        releaseLocks()
    }

    private fun openSocket(wsUrl: String) {
        webSocket?.cancel()
        val request = Request.Builder().url(wsUrl).build()
        webSocket = client.newWebSocket(request, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _connected.value = true
                sendRegister()
                startStatusLoop()
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                handleIncoming(text)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                handleClosed()
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                handleClosed()
            }
        })
    }

    private fun handleClosed() {
        _connected.value = false
        statusJob?.cancel()
        if (shouldReconnect) {
            scheduleReconnect()
        }
    }

    private fun scheduleReconnect() {
        val url = _serverUrl.value ?: return
        reconnectJob?.cancel()
        reconnectJob = scope.launch {
            delay(2500)
            if (shouldReconnect && isActive) {
                openSocket(url)
            }
        }
    }

    private fun startStatusLoop() {
        statusJob?.cancel()
        statusJob = scope.launch {
            while (isActive && _connected.value) {
                sendStatusUpdate()
                delay(1000)
            }
        }
    }

    private fun sendRegister() {
        val snap = statusProvider()
        val json = JSONObject()
            .put("type", "register_device")
            .put("device_id", deviceId)
            .put("device_name", deviceName)
            .put("sensor_source", snap.sensorSource)
            .put("battery_pct", readBatteryPct())
        webSocket?.send(json.toString())
    }

    fun sendStatusUpdate() {
        val snap = statusProvider()
        val json = JSONObject()
            .put("type", "status_update")
            .put("sensor_source", snap.sensorSource)
            .put("playback_state", snap.playbackState)
            .put("current_time_sec", snap.currentTimeSec)
            .put("duration_sec", snap.durationSec)
            .put("current_video", snap.currentVideo)
            .put("battery_pct", readBatteryPct())
        webSocket?.send(json.toString())
    }

    private fun handleIncoming(raw: String) {
        val msg = runCatching { JSONObject(raw) }.getOrNull() ?: return
        when (msg.optString("type").lowercase()) {
            "ping" -> {
                val pong = JSONObject()
                    .put("type", "pong")
                    .put("ts", msg.optLong("ts", System.currentTimeMillis()))
                webSocket?.send(pong.toString())
            }
            "play" -> {
                val pos = if (msg.has("position_sec")) msg.optDouble("position_sec") else null
                listener.onPlay(pos)
            }
            "pause" -> listener.onPause()
            "stop" -> listener.onStop()
            "seek" -> listener.onSeek(msg.optDouble("position_sec", 0.0))
            "load_local_file" -> listener.onLoadLocalFile(
                filename = msg.optString("filename", ""),
                autoPlay = msg.optBoolean("auto_play", false),
            )
            "load_url" -> listener.onLoadUrl(
                url = msg.optString("url", ""),
                autoPlay = msg.optBoolean("auto_play", false),
            )
            "recenter" -> listener.onRecenter()
        }
    }

    private fun readBatteryPct(): Int {
        val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            ?: return -1
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        if (level < 0 || scale <= 0) return -1
        return (level * 100) / scale
    }

    @Suppress("DEPRECATION")
    private fun acquireLocks() {
        val wm = appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        if (wifiLock == null) {
            val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else {
                WifiManager.WIFI_MODE_FULL_HIGH_PERF
            }
            wifiLock = wm.createWifiLock(mode, "VRBox:RemoteWifiLock").apply {
                setReferenceCounted(false)
            }
        }
        wifiLock?.takeIf { !it.isHeld }?.acquire()

        val pm = appContext.getSystemService(Context.POWER_SERVICE) as PowerManager
        if (wakeLock == null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VRBox:RemoteWakeLock").apply {
                setReferenceCounted(false)
            }
        }
        wakeLock?.takeIf { !it.isHeld }?.acquire(4 * 60 * 60 * 1000L)
    }

    private fun releaseLocks() {
        wifiLock?.takeIf { it.isHeld }?.release()
        wakeLock?.takeIf { it.isHeld }?.release()
    }
}
