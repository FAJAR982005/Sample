package com.vrbox.otgplayer.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusTarget
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vrbox.otgplayer.data.AppSettings
import com.vrbox.otgplayer.sensor.Quaternion
import com.vrbox.otgplayer.sensor.SensorSource
import com.vrbox.otgplayer.sensor.SensorTelemetry
import com.vrbox.otgplayer.sensor.UsbStatus
import com.vrbox.otgplayer.ui.signed
import com.vrbox.otgplayer.ui.theme.Horizon
import com.vrbox.otgplayer.ui.theme.VrIcons

@Composable
fun HomeScreen(
    telemetry: SensorTelemetry,
    usbStatus: UsbStatus,
    settings: AppSettings,
    orientation: () -> Quaternion,
    onPickVideo: () -> Unit,
    onPlayUrl: (String) -> String?,
    onReconnectUsb: () -> Unit,
    onCalibrate: () -> Unit,
    onOpenSettings: () -> Unit,
    snackbarHost: SnackbarHostState = remember { SnackbarHostState() },
    remoteSlot: @Composable () -> Unit = {},
) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding()) {
                val wide = maxWidth >= 640.dp
                val sensorPane = @Composable { modifier: Modifier ->
                    SensorPane(telemetry, usbStatus, settings, orientation, onReconnectUsb, onCalibrate, modifier)
                }
                val videoPane = @Composable { modifier: Modifier ->
                    VideoPane(settings, onPickVideo, onPlayUrl, onOpenSettings, remoteSlot, modifier)
                }
                Column(
                    Modifier
                        .fillMaxSize()
                        // Menerima fokus awal, supaya di Android 7 dan 8 kolom URL tidak langsung memunculkan keyboard.
                        .focusTarget()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 20.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    if (wide) {
                        Column(Modifier.widthIn(max = 1080.dp)) {
                            Row(
                                Modifier.fillMaxWidth().padding(bottom = 14.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                AppTitle()
                                SourceBadge(telemetry.source)
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                                sensorPane(Modifier.weight(1.15f))
                                videoPane(Modifier.weight(1f))
                            }
                        }
                    } else {
                        Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
                            AppTitle()
                            SourceBadge(telemetry.source, Modifier.padding(top = 10.dp))
                        }
                        sensorPane(Modifier)
                        videoPane(Modifier.padding(top = 24.dp))
                    }
                }
            }
            SnackbarHost(snackbarHost, Modifier.align(Alignment.BottomCenter).safeDrawingPadding())
        }
    }
}

@Composable
private fun AppTitle() {
    Text(
        "VRBox OTG Player",
        Modifier.semantics { heading() },
        style = MaterialTheme.typography.headlineSmall,
    )
}

@Composable
private fun SourceBadge(source: SensorSource, modifier: Modifier = Modifier) {
    val tint by animateColorAsState(Horizon.of(source), label = "badge")
    Row(
        modifier
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.14f))
            .padding(start = 10.dp, end = 14.dp, top = 7.dp, bottom = 7.dp)
            .semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(source.icon, contentDescription = "Sumber sensor aktif", Modifier.size(18.dp), tint = tint)
        Text(source.label, style = MaterialTheme.typography.labelLarge, color = tint)
    }
}

private val SensorSource.icon: ImageVector
    get() = when (this) {
        SensorSource.USB_ESP32 -> VrIcons.Usb
        SensorSource.BUILT_IN -> VrIcons.Rotation
        SensorSource.VIRTUAL -> VrIcons.Compass
    }

@Composable
private fun SensorPane(
    telemetry: SensorTelemetry,
    usbStatus: UsbStatus,
    settings: AppSettings,
    orientation: () -> Quaternion,
    onReconnectUsb: () -> Unit,
    onCalibrate: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.surface) {
        Column(Modifier.padding(12.dp)) {
            LensPreview(
                viewer = settings.viewerProfile,
                ipdOffsetMm = settings.ipdOffsetMm,
                orientation = orientation,
                modifier = Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium),
            )
            Row(Modifier.fillMaxWidth().padding(top = 14.dp)) {
                Readout("Pitch", telemetry.angles.pitch, Modifier.weight(1f))
                Readout("Yaw", telemetry.angles.yaw, Modifier.weight(1f))
                Readout("Roll", telemetry.angles.roll, Modifier.weight(1f))
            }
            Column(
                Modifier.padding(horizontal = 6.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                val rate = if (telemetry.sampleRateHz > 0) ", ${telemetry.sampleRateHz} data/detik" else ""
                StatusLine("Sumber", telemetry.detail + rate)
                StatusLine("USB OTG", usbStatus.describe(telemetry.source))
            }
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val fill = Modifier.fillMaxHeight()
                PaneButton(VrIcons.Refresh, "Hubungkan Ulang USB\u00A0OTG", onReconnectUsb, fill.weight(1.25f))
                PaneButton(VrIcons.Recenter, "Kalibrasi / Recenter", onCalibrate, fill.weight(1f))
            }
        }
    }
}

@Composable
private fun Readout(label: String, degrees: Float, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            signed(degrees) + "°",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Normal),
            maxLines = 1,
            softWrap = false,
        )
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StatusLine(label: String, value: String) {
    Row {
        Text(
            label,
            Modifier.widthIn(min = 72.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}

private fun UsbStatus.describe(source: SensorSource) = when (this) {
    UsbStatus.NotSupported -> "HP ini tidak mendukung USB OTG"
    UsbStatus.Disconnected -> "Tidak ada ESP32 terdeteksi"
    UsbStatus.AwaitingPermission -> "Izinkan akses USB pada dialog Android"
    UsbStatus.PermissionDenied -> "Izin belum diberikan. Ketuk Hubungkan Ulang."
    UsbStatus.Connecting -> "Menghubungkan"
    is UsbStatus.Failed -> message
    is UsbStatus.Connected ->
        if (source == SensorSource.USB_ESP32) "Terhubung ($deviceName)"
        else "Terhubung, menunggu data pitch,yaw,roll di 115200 baud"
}

@Composable
private fun PaneButton(icon: ImageVector, label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 56.dp),
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Icon(icon, contentDescription = null, Modifier.size(20.dp))
        Text(
            label,
            Modifier.padding(start = 8.dp),
            style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp, lineHeight = 17.sp),
        )
    }
}

@Composable
private fun VideoPane(
    settings: AppSettings,
    onPickVideo: () -> Unit,
    onPlayUrl: (String) -> String?,
    onOpenSettings: () -> Unit,
    remoteSlot: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    var url by rememberSaveable { mutableStateOf("") }
    var urlError by rememberSaveable { mutableStateOf<String?>(null) }
    val submitUrl = { urlError = onPlayUrl(url) }

    Column(modifier.fillMaxWidth()) {
        Button(
            onClick = onPickVideo,
            modifier = Modifier.fillMaxWidth().heightIn(min = 64.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            Icon(VrIcons.VideoLibrary, contentDescription = null)
            Text(
                "Pilih Video VR dari HP",
                Modifier.padding(start = 12.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }

        OutlinedTextField(
            value = url,
            onValueChange = {
                url = it
                urlError = null
            },
            modifier = Modifier.fillMaxWidth().padding(top = 18.dp),
            label = { Text("URL video MP4") },
            placeholder = { Text("https://contoh.com/video.mp4", maxLines = 1) },
            leadingIcon = { Icon(VrIcons.Link, contentDescription = null) },
            isError = urlError != null,
            supportingText = urlError?.let { message -> { Text(message) } },
            singleLine = true,
            shape = MaterialTheme.shapes.medium,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { submitUrl() }),
        )
        OutlinedButton(
            onClick = { submitUrl() },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp).heightIn(min = 52.dp),
            shape = MaterialTheme.shapes.medium,
        ) {
            Text("Putar dari URL", color = MaterialTheme.colorScheme.onSurface)
        }

        SettingsRow(settings, onOpenSettings, Modifier.padding(top = 20.dp))

        remoteSlot()

        Text(
            "Saat menonton: ketuk untuk putar atau jeda, ketuk dua kali untuk recenter, " +
                "tekan lama untuk membuka kontrol.",
            Modifier.fillMaxWidth().padding(top = 18.dp, bottom = 8.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun SettingsRow(settings: AppSettings, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
    ) {
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(VrIcons.Settings, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
            Column(Modifier.weight(1f)) {
                Text("Pengaturan", style = MaterialTheme.typography.titleMedium)
                val mode = if (settings.splitScreenByDefault) "Split-screen" else "1 layar"
                Text(
                    "Video ${settings.projection.shortLabel}, $mode, lensa ${settings.viewer.label}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                VrIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
