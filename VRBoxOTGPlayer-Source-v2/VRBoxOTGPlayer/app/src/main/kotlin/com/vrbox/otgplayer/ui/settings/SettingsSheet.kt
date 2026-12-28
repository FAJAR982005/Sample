package com.vrbox.otgplayer.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vrbox.otgplayer.data.AppSettings
import com.vrbox.otgplayer.sensor.Quaternion
import com.vrbox.otgplayer.vr.VideoProjection
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsSheet(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        SettingsContent(settings, onChange)
    }
}

@Composable
fun SettingsContent(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 24.dp),
    ) {
        Text(
            "Pengaturan",
            Modifier.padding(bottom = 4.dp).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
        )

        Section("Format video") {
            Column(Modifier.selectableGroup()) {
                for (projection in VideoProjection.entries) {
                    SettingChoice(
                        label = projection.label,
                        selected = settings.projection == projection,
                        onSelect = { onChange { it.copy(projection = projection) } },
                    )
                }
            }
        }

        Section("Tampilan VR") {
            SettingSwitch(
                label = "Mulai dalam split-screen",
                description = "Matikan untuk membuka video dalam Mode Normal 1 layar",
                checked = settings.splitScreenByDefault,
                onChange = { on -> onChange { it.copy(splitScreenByDefault = on) } },
            )
        }

        Section("Lensa headset") {
            ViewerSettings(settings, onChange)
        }

        Section("Arah sensor ESP32") {
            // Membalik sumbu membuat kalibrasi kemiringan yang lama tidak berlaku lagi.
            SettingSwitch("Invert Pitch", settings.invertPitch, { on ->
                onChange { it.copy(invertPitch = on, sensorMount = Quaternion.Identity) }
            })
            SettingSwitch("Invert Yaw", settings.invertYaw, { on ->
                onChange { it.copy(invertYaw = on, sensorMount = Quaternion.Identity) }
            })
            SettingSwitch("Invert Roll", settings.invertRoll, { on ->
                onChange { it.copy(invertRoll = on, sensorMount = Quaternion.Identity) }
            })
        }

        Section("Virtual Gyroscope") {
            SettingSlider(
                label = "Low-Pass Filter (alpha)",
                description = "Kecil lebih stabil, besar lebih cepat mengikuti kepala",
                value = settings.lowPassAlpha,
                valueText = String.format(Locale.US, "%.2f", settings.lowPassAlpha),
                range = AppSettings.LOW_PASS_RANGE,
                onChange = { alpha -> onChange { it.copy(lowPassAlpha = alpha) } },
            )
        }

        Section("Diagnostik") {
            SettingSwitch(
                label = "HUD Debug",
                description = "Tampilkan sumber sensor dan sudut di pojok atas pemutar",
                checked = settings.debugHud,
                onChange = { on -> onChange { it.copy(debugHud = on) } },
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 16.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Text(
            title,
            Modifier.padding(top = 18.dp, bottom = 6.dp).semantics { heading() },
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.secondary,
        )
        content()
    }
}
