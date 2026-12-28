package com.vrbox.otgplayer.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.vrbox.otgplayer.data.AppSettings
import com.vrbox.otgplayer.sensor.SensorTelemetry
import com.vrbox.otgplayer.ui.settings.ViewerSettings
import com.vrbox.otgplayer.ui.signed
import com.vrbox.otgplayer.ui.theme.VrIcons
import com.vrbox.otgplayer.vr.Eye
import com.vrbox.otgplayer.vr.LensGeometry
import com.vrbox.otgplayer.vr.VideoProjection
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * Menempatkan [content] di tengah layar, atau sekali di tiap pusat lensa saat split-screen, supaya
 * tetap terbaca lewat headset dan tidak jatuh tepat di garis pemisah.
 */
@Composable
fun PerEye(geometry: LensGeometry?, content: @Composable () -> Unit) {
    if (geometry == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { content() }
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val half = maxWidth / 2
        for (eye in Eye.entries) {
            val halfCenter = if (eye == Eye.LEFT) 0.25f else 0.75f
            Box(
                Modifier
                    .offset(
                        x = half * eye.ordinal + maxWidth * (geometry.lensCenterX(eye) - halfCenter),
                        y = maxHeight * (geometry.lensCenterY() - 0.5f),
                    )
                    .width(half)
                    .fillMaxHeight(),
                contentAlignment = Alignment.Center,
            ) { content() }
        }
    }
}

/** Bingkai mode Cardboard ala YouTube VR: garis tengah, roda gigi di bawah, panah kembali di pojok. */
@Composable
fun BoxScope.VrChrome(
    showButtons: Boolean,
    controlsOpen: Boolean,
    onBack: () -> Unit,
    onOpenViewer: () -> Unit,
) {
    // Garis selalu mulai di 12% tinggi layar, dan lebih pendek saat bar kontrol menempati bagian bawah.
    val height = if (controlsOpen) 0.56f else 0.76f
    Box(
        Modifier
            .align(BiasAlignment(0f, 0.24f / (1f - height) - 1f))
            .fillMaxHeight(height)
            .width(1.5.dp)
            .background(Color.White.copy(alpha = 0.9f)),
    )
    if (showButtons) {
        IconButton(onOpenViewer, Modifier.align(Alignment.BottomCenter).size(48.dp)) {
            Icon(VrIcons.Settings, contentDescription = "Pengaturan lensa", tint = Color.White)
        }
        IconButton(onBack, Modifier.align(Alignment.TopStart).padding(4.dp)) {
            Icon(VrIcons.Back, contentDescription = "Kembali", tint = Color.White)
        }
    }
}

@Composable
fun FlashIcon(icon: ImageVector) {
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.5f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(40.dp), tint = Color.White.copy(alpha = 0.92f))
    }
}

@Composable
fun GestureHint() {
    Text(
        "Ketuk: putar atau jeda\nKetuk 2x: recenter\nTekan lama: kontrol",
        Modifier
            .clip(MaterialTheme.shapes.medium)
            .background(Color.Black.copy(alpha = 0.6f))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodySmall,
        color = Color.White,
        textAlign = TextAlign.Center,
    )
}

@Composable
fun DebugHud(telemetry: SensorTelemetry, modifier: Modifier = Modifier) {
    val a = telemetry.angles
    Text(
        listOf(
            telemetry.source.label, "P ${signed(a.pitch)}", "Y ${signed(a.yaw)}", "R ${signed(a.roll)}",
        ).joinToString("  "),
        modifier
            .clip(MaterialTheme.shapes.small)
            .background(Color.Black.copy(alpha = 0.4f))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White.copy(alpha = 0.75f),
    )
}

@Composable
fun PlayerControls(
    title: String,
    playback: VrPlayback,
    splitScreen: Boolean,
    projection: VideoProjection,
    onBack: () -> Unit,
    onTogglePlay: () -> Unit,
    onRecenter: () -> Unit,
    onSplitScreen: (Boolean) -> Unit,
    onProjection: (VideoProjection) -> Unit,
    onOpenViewer: () -> Unit,
) {
    val shade = Color.Black.copy(alpha = 0.82f)
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.SpaceBetween) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(shade, Color.Transparent)))
                .padding(start = 4.dp, end = 20.dp, top = 4.dp, bottom = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onBack) { Icon(VrIcons.Back, contentDescription = "Kembali", tint = Color.White) }
            Text(
                title,
                Modifier.padding(start = 8.dp),
                color = Color.White,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            Modifier
                .fillMaxWidth()
                .background(Brush.verticalGradient(0f to Color.Transparent, 0.3f to shade, 1f to shade))
                .padding(start = 20.dp, end = 20.dp, top = 32.dp, bottom = 12.dp),
        ) {
            SeekBar(playback)
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                FilledIconButton(onTogglePlay, Modifier.size(48.dp)) {
                    val playing = playback.playWhenReady && !playback.hasEnded
                    Icon(
                        if (playing) VrIcons.Pause else VrIcons.Play,
                        contentDescription = if (playing) "Jeda" else "Putar",
                    )
                }
                BarButton(VrIcons.Recenter, "Recenter", onRecenter)
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    FormatPicker(projection, onProjection)
                }
                if (splitScreen) {
                    BarButton(VrIcons.Settings, "Lensa", onOpenViewer)
                    BarButton(VrIcons.SingleScreen, "1 Layar") { onSplitScreen(false) }
                } else {
                    BarButton(VrIcons.Headset, "Split VR") { onSplitScreen(true) }
                }
            }
        }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, onClick: () -> Unit) {
    TextButton(onClick, shape = MaterialTheme.shapes.medium) {
        Icon(icon, contentDescription = null, Modifier.size(20.dp), tint = Color.White)
        Text(label, Modifier.padding(start = 6.dp), color = Color.White, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun FormatPicker(selected: VideoProjection, onSelect: (VideoProjection) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.widthIn(max = 280.dp)) {
        VideoProjection.entries.forEachIndexed { i, projection ->
            SegmentedButton(
                selected = projection == selected,
                onClick = { onSelect(projection) },
                shape = SegmentedButtonDefaults.itemShape(i, VideoProjection.entries.size),
                icon = {},
                modifier = Modifier.semantics { contentDescription = projection.label },
            ) {
                Text(
                    projection.shortLabel,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
    }
}

@Composable
private fun SeekBar(playback: VrPlayback) {
    var positionMs by remember { mutableLongStateOf(playback.positionMs) }
    var durationMs by remember { mutableLongStateOf(playback.durationMs) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubTarget by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(playback) {
        while (true) {
            positionMs = playback.positionMs
            durationMs = playback.durationMs
            delay(250)
        }
    }

    val shown = if (scrubbing) scrubTarget else positionMs.toFloat()
    val end = durationMs.coerceAtLeast(1L).toFloat()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        TimeText(shown.toLong())
        Slider(
            value = shown.coerceIn(0f, end),
            onValueChange = {
                scrubbing = true
                scrubTarget = it
            },
            onValueChangeFinished = {
                playback.seekTo(scrubTarget.toLong())
                positionMs = scrubTarget.toLong()
                scrubbing = false
            },
            valueRange = 0f..end,
            enabled = durationMs > 0,
            modifier = Modifier.weight(1f).semantics { contentDescription = "Posisi video" },
        )
        TimeText(durationMs)
    }
}

@Composable
private fun TimeText(ms: Long) {
    val s = ms / 1000
    val text = if (s >= 3600) {
        String.format(Locale.US, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60)
    } else {
        String.format(Locale.US, "%d:%02d", s / 60, s % 60)
    }
    Text(text, color = Color.White, style = MaterialTheme.typography.bodyMedium)
}

/** Panel lensa hanya menutup separuh kanan, supaya mata kiri tetap terlihat saat slider digeser. */
@Composable
fun BoxScope.ViewerPanel(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onClose: () -> Unit,
) {
    Surface(
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.5f),
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 8.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Lensa headset", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                IconButton(onClose) { Icon(VrIcons.Close, contentDescription = "Tutup") }
            }
            ViewerSettings(
                settings,
                onChange,
                Modifier.verticalScroll(rememberScrollState()).padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            )
        }
    }
}

@Composable
fun BoxScope.PlaybackError(message: String, onRetry: () -> Unit, onBack: () -> Unit) {
    Surface(
        Modifier.align(Alignment.Center).padding(24.dp).widthIn(max = 420.dp),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Column(Modifier.padding(24.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(VrIcons.Error, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                Text(message, style = MaterialTheme.typography.bodyLarge)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
            ) {
                OutlinedButton(onBack, shape = MaterialTheme.shapes.medium) { Text("Kembali") }
                Button(onRetry, shape = MaterialTheme.shapes.medium) { Text("Coba Lagi") }
            }
        }
    }
}
