package com.vrbox.otgplayer.ui.player

import android.opengl.GLSurfaceView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import com.vrbox.otgplayer.VideoItem
import com.vrbox.otgplayer.data.AppSettings
import com.vrbox.otgplayer.sensor.SensorTelemetry
import com.vrbox.otgplayer.sensor.SmartVrSensorManager
import com.vrbox.otgplayer.ui.theme.VrIcons
import com.vrbox.otgplayer.vr.LensGeometry
import com.vrbox.otgplayer.vr.RenderConfig
import com.vrbox.otgplayer.vr.ScreenDensity
import com.vrbox.otgplayer.vr.VideoProjection
import com.vrbox.otgplayer.vr.VrRenderer
import kotlinx.coroutines.delay

private const val FLASH_MS = 650L
private const val HINT_MS = 4_500L
private const val DEGREES_PER_WIDTH = 90f

@Composable
fun PlayerScreen(
    video: VideoItem,
    sensors: SmartVrSensorManager,
    telemetry: SensorTelemetry,
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val density = remember { ScreenDensity.of(context) }
    val playback = remember(video) { VrPlayback(context, video.uri) }
    val renderer = remember(playback) {
        VrRenderer(density, headOrientation = { sensors.headOrientation() }, onSurfaceReady = playback::attachSurface)
    }
    val glView = remember(renderer) {
        GLSurfaceView(context).apply {
            setEGLContextClientVersion(2)
            preserveEGLContextOnPause = true
            setRenderer(renderer)
        }
    }

    // Pilihan di dalam pemutar hanya berlaku untuk video ini; nilai awalnya dari Pengaturan.
    var splitScreen by remember(video) { mutableStateOf(settings.splitScreenByDefault) }
    var projection by remember(video) { mutableStateOf(settings.projection) }
    var showControls by remember { mutableStateOf(false) }
    var showViewerPanel by remember { mutableStateOf(false) }

    ImmersiveLandscape()
    BackHandler { if (showViewerPanel) showViewerPanel = false else onBack() }

    LifecycleStartEffect(glView) {
        glView.onResume()
        playback.onHostStart()
        onStopOrDispose {
            playback.onHostStop()
            glView.onPause()
        }
    }
    DisposableEffect(renderer) {
        sensors.recenter()
        onDispose {
            playback.release()
            renderer.release()
        }
    }
    SideEffect {
        renderer.config = RenderConfig(
            splitScreen = splitScreen,
            projection = projection,
            viewer = settings.viewerProfile,
            correctsLens = settings.viewer.correctsLens,
            ipdOffsetMm = settings.ipdOffsetMm,
        )
    }

    var flashIcon by remember { mutableStateOf(VrIcons.Play) }
    var flashCount by remember { mutableIntStateOf(0) }
    var flashVisible by remember { mutableStateOf(false) }
    fun flash(icon: ImageVector) {
        flashIcon = icon
        flashCount++
        flashVisible = true
    }
    LaunchedEffect(flashCount) {
        delay(FLASH_MS)
        flashVisible = false
    }

    val togglePlay = { flash(if (playback.togglePlay()) VrIcons.Play else VrIcons.Pause) }
    val recenter = {
        sensors.recenter()
        flash(VrIcons.Recenter)
    }

    var showHint by remember { mutableStateOf(true) }
    LaunchedEffect(playback.isBuffering) {
        if (!playback.isBuffering) {
            delay(HINT_MS)
            showHint = false
        }
    }

    // Di mode 1 layar geser jari juga berguna untuk melihat sekeliling, bukan hanya tanpa magnetometer.
    val dragEnabled by rememberUpdatedState(telemetry.yawNeedsTouch || !splitScreen)

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(factory = { glView }, modifier = Modifier.fillMaxSize())

        val widthPx = constraints.maxWidth
        val heightPx = constraints.maxHeight
        val geometry = remember(settings.viewerProfile, settings.ipdOffsetMm, widthPx, heightPx, splitScreen) {
            if (!splitScreen) return@remember null
            LensGeometry(
                settings.viewerProfile, settings.ipdOffsetMm,
                density.widthMeters(widthPx), density.heightMeters(heightPx),
            )
        }

        Box(
            Modifier
                .fillMaxSize()
                .semantics {
                    contentDescription = "Video ${video.title}"
                    onClick(label = "putar atau jeda") { togglePlay(); true }
                    onLongClick(label = "tampilkan kontrol") { showControls = !showControls; true }
                }
                .pointerInput(playback) {
                    detectTapGestures(
                        onTap = { togglePlay() },
                        onDoubleTap = { recenter() },
                        onLongPress = {
                            showHint = false
                            showControls = !showControls
                        },
                    )
                }
                .pointerInput(playback) {
                    detectHorizontalDragGestures { _, dx ->
                        if (dragEnabled) sensors.addTouchYaw(-dx / size.width * DEGREES_PER_WIDTH)
                    }
                },
        )

        if (splitScreen) {
            VrChrome(
                showButtons = !showControls && !showViewerPanel,
                controlsOpen = showControls && !showViewerPanel,
                onBack = onBack,
                onOpenViewer = { showViewerPanel = true },
            )
        }

        PerEye(geometry) {
            AnimatedVisibility(flashVisible, enter = fadeIn(), exit = fadeOut()) { FlashIcon(flashIcon) }
            if (playback.isBuffering && playback.errorMessage == null && !flashVisible) {
                CircularProgressIndicator(color = Color.White.copy(alpha = 0.85f))
            }
            AnimatedVisibility(
                showHint && !flashVisible && !playback.isBuffering && !showControls && !showViewerPanel,
                enter = fadeIn(),
                exit = fadeOut(),
            ) { GestureHint() }
        }

        AnimatedVisibility(showControls && !showViewerPanel, enter = fadeIn(), exit = fadeOut()) {
            PlayerControls(
                title = video.title,
                playback = playback,
                splitScreen = splitScreen,
                projection = projection,
                onBack = onBack,
                onTogglePlay = { playback.togglePlay() },
                onRecenter = recenter,
                onSplitScreen = { splitScreen = it },
                onProjection = { projection = it },
                onOpenViewer = { showViewerPanel = true },
            )
        }

        if (settings.debugHud) {
            DebugHud(telemetry, Modifier.align(Alignment.TopEnd).padding(12.dp))
        }

        if (showViewerPanel) {
            ViewerPanel(settings, onSettingsChange, onClose = { showViewerPanel = false })
        }

        playback.errorMessage?.let { message ->
            PlaybackError(message, onRetry = playback::retry, onBack = onBack)
        }
    }
}
