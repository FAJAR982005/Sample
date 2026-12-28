package com.vrbox.otgplayer.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.vrbox.otgplayer.R
import com.vrbox.otgplayer.sensor.SensorSource

/**
 * Warna diambil dari attitude indicator pesawat: langit biru di atas, tanah tembaga di bawah.
 * Aksen utamanya hangat dan redup supaya mata tidak silau sebelum masuk ke headset.
 */
object Horizon {
    val Ink = Color(0xFF0E1315)
    val Panel = Color(0xFF171E21)
    val PanelHigh = Color(0xFF222B2F)
    val Line = Color(0xFF344046)
    val Text = Color(0xFFE6ECEB)
    val Muted = Color(0xFF9EADB1)
    val Copper = Color(0xFFE9AC82)
    val CopperDeep = Color(0xFF3B2113)
    val Sky = Color(0xFF8CC8DA)
    val SkyDeep = Color(0xFF123743)
    val Moss = Color(0xFFAAD39B)
    val Straw = Color(0xFFE3CE84)
    val Alert = Color(0xFFF2A698)

    fun of(source: SensorSource) = when (source) {
        SensorSource.USB_ESP32 -> Moss
        SensorSource.BUILT_IN -> Sky
        SensorSource.VIRTUAL -> Straw
    }
}

/**
 * B612 dirancang untuk layar kokpit Airbus: angka dan huruf tetap terbaca saat kecil,
 * dan semua angkanya selebar sama sehingga pembacaan sensor tidak bergoyang.
 */
private val B612 = FontFamily(
    Font(R.font.b612_regular, FontWeight.Normal),
    Font(R.font.b612_bold, FontWeight.Bold),
)

private val colors = darkColorScheme(
    primary = Horizon.Copper,
    onPrimary = Horizon.CopperDeep,
    primaryContainer = Color(0xFF53331F),
    onPrimaryContainer = Color(0xFFFFDCC6),
    secondary = Horizon.Sky,
    onSecondary = Horizon.SkyDeep,
    secondaryContainer = Color(0xFF22424D),
    onSecondaryContainer = Color(0xFFD2EDF5),
    background = Horizon.Ink,
    onBackground = Horizon.Text,
    surface = Horizon.Panel,
    onSurface = Horizon.Text,
    onSurfaceVariant = Horizon.Muted,
    surfaceVariant = Horizon.PanelHigh,
    surfaceContainerLowest = Horizon.Ink,
    surfaceContainerLow = Horizon.Panel,
    surfaceContainer = Horizon.Panel,
    surfaceContainerHigh = Horizon.PanelHigh,
    surfaceContainerHighest = Color(0xFF2B363B),
    outline = Color(0xFF5B6A70),
    outlineVariant = Horizon.Line,
    error = Horizon.Alert,
    onError = Color(0xFF45130A),
)

private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal) =
    TextStyle(fontFamily = B612, fontWeight = weight, fontSize = size.sp, lineHeight = line.sp)

private val typography = Typography(
    headlineSmall = style(22, 28, FontWeight.Bold),
    titleLarge = style(19, 26, FontWeight.Bold),
    titleMedium = style(15, 21, FontWeight.Bold),
    titleSmall = style(14, 20, FontWeight.Bold),
    bodyLarge = style(15, 22),
    bodyMedium = style(14, 20),
    bodySmall = style(12, 17),
    labelLarge = style(14, 20, FontWeight.Bold),
    labelMedium = style(12, 16),
    labelSmall = style(11, 15),
)

private val shapes = Shapes(
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(26.dp),
)

@Composable
fun VRBoxTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = colors, typography = typography, shapes = shapes, content = content)
}
