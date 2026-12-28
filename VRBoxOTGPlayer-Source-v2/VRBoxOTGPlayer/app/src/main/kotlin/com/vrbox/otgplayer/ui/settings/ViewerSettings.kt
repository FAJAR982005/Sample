package com.vrbox.otgplayer.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.vrbox.otgplayer.data.AppSettings
import com.vrbox.otgplayer.ui.signed
import com.vrbox.otgplayer.vr.ViewerPreset
import com.vrbox.otgplayer.vr.ViewerProfile
import java.util.Locale

/** Pilihan profil lensa, dipakai di lembar pengaturan dan di panel lensa pada pemutar. */
@Composable
fun ViewerSettings(
    settings: AppSettings,
    onChange: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        Column(Modifier.selectableGroup()) {
            for (preset in ViewerPreset.entries) {
                SettingChoice(
                    label = preset.label,
                    description = preset.description,
                    selected = settings.viewer == preset,
                    onSelect = { onChange { it.copy(viewer = preset) } },
                )
            }
        }

        SettingSlider(
            label = "Offset mata (IPD)",
            description = "Geser sampai kedua gambar menyatu tanpa mata terasa tegang",
            value = settings.ipdOffsetMm,
            valueText = signed(settings.ipdOffsetMm) + " mm",
            range = AppSettings.IPD_RANGE_MM,
            onChange = { mm -> onChange { it.copy(ipdOffsetMm = mm) } },
        )

        if (settings.viewer == ViewerPreset.CUSTOM) {
            val lens = settings.customViewer
            fun edit(change: (ViewerProfile) -> ViewerProfile) =
                onChange { it.copy(customViewer = change(it.customViewer)) }

            SettingSlider(
                "Jarak layar ke lensa", lens.screenToLensMm, millimeters(lens.screenToLensMm), 30f..60f,
                { mm -> edit { it.copy(screenToLensMm = mm) } },
            )
            SettingSlider(
                "Jarak antar lensa", lens.interLensMm, millimeters(lens.interLensMm), 52f..74f,
                { mm -> edit { it.copy(interLensMm = mm) } },
            )
            SettingSlider(
                "Posisi vertikal lensa", lens.verticalOffsetMm, millimeters(lens.verticalOffsetMm), -10f..10f,
                { mm -> edit { it.copy(verticalOffsetMm = mm) } },
            )
            SettingSlider(
                "Distorsi k1", lens.k1, decimals(lens.k1), 0f..0.8f,
                { k -> edit { it.copy(k1 = k) } },
                description = "Luruskan garis di bagian tengah lebih dulu",
            )
            SettingSlider(
                "Distorsi k2", lens.k2, decimals(lens.k2), 0f..0.8f,
                { k -> edit { it.copy(k2 = k) } },
                description = "Lalu luruskan garis di dekat tepi",
            )
            SettingSlider(
                "Sudut pandang", lens.fovDeg, String.format(Locale.US, "%.0f°", lens.fovDeg * 2), 30f..60f,
                { deg -> edit { it.copy(fovDeg = deg) } },
            )
        }
    }
}

private fun millimeters(value: Float) = String.format(Locale.US, "%.1f mm", value)
private fun decimals(value: Float) = String.format(Locale.US, "%.2f", value)
