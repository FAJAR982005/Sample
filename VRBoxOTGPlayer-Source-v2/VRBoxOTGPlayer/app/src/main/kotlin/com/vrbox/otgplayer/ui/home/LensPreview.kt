package com.vrbox.otgplayer.ui.home

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.vrbox.otgplayer.sensor.Quaternion
import com.vrbox.otgplayer.ui.theme.Horizon
import com.vrbox.otgplayer.vr.Eye
import com.vrbox.otgplayer.vr.LensGeometry
import com.vrbox.otgplayer.vr.ScreenDensity
import com.vrbox.otgplayer.vr.ViewerProfile
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private val SkyFill = Color(0xFF1F5263)
private val SkyGrid = Color(0xFF3F7A8C)
private val GroundFill = Color(0xFF6B432B)
private val GroundGrid = Color(0xFF8F5F40)
private val HorizonLine = Color(0xFFF4E3CF)

/**
 * Miniatur layar VR yang mengikuti sensor secara langsung: cakrawala dan garis bola 360° digambar
 * lewat [LensGeometry] yang sama dengan pemutar, jadi bentuk lensanya persis seperti nanti di headset.
 */
@Composable
fun LensPreview(
    viewer: ViewerProfile,
    ipdOffsetMm: Float,
    orientation: () -> Quaternion,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val metrics = LocalResources.current.displayMetrics
    val longSide = max(metrics.widthPixels, metrics.heightPixels)
    val shortSide = min(metrics.widthPixels, metrics.heightPixels)
    val geometry = remember(viewer, ipdOffsetMm, longSide, shortSide) {
        val density = ScreenDensity.of(context)
        LensGeometry(viewer, ipdOffsetMm, density.widthMeters(longSide), density.heightMeters(shortSide))
    }

    var head by remember { mutableStateOf(orientation()) }
    LaunchedEffect(orientation) {
        while (true) withFrameNanos { head = orientation() }
    }

    val painter = remember(geometry) { LensPainter(geometry) }
    Canvas(
        modifier
            .aspectRatio(longSide / shortSide.toFloat())
            .semantics { contentDescription = "Pratinjau arah pandang dan bentuk lensa" },
    ) {
        with(painter) { draw(head) }
    }
}

private class LensPainter(private val geometry: LensGeometry) {
    private val matrix = FloatArray(16)
    private val point = FloatArray(2)

    fun DrawScope.draw(head: Quaternion) {
        head.toMatrix(matrix)
        drawRect(Color.Black)
        for (eye in Eye.entries) drawEye(eye)

        val lineX = size.width / 2f
        drawLine(
            Color.White.copy(alpha = 0.85f),
            Offset(lineX, size.height * 0.12f),
            Offset(lineX, size.height * 0.88f),
            strokeWidth = 1.dp.toPx(),
        )
    }

    private fun DrawScope.drawEye(eye: Eye) {
        clipPath(outline(eye)) {
            drawRect(SkyFill)
            drawPath(groundPath(eye), GroundFill)
            drawPath(gridPath(eye, above = true), SkyGrid, style = Stroke(1.dp.toPx()))
            drawPath(gridPath(eye, above = false), GroundGrid, style = Stroke(1.dp.toPx()))
            drawPath(parallel(eye, 0f), HorizonLine, style = Stroke(1.75.dp.toPx()))

            // Titik "depan": tempat pandangan kembali setelah Recenter.
            project(eye, 0f, 0f, -1f)?.let { drawCircle(HorizonLine, 5.dp.toPx(), it) }
        }
        // Penanda tetap di pusat lensa, seperti simbol pesawat pada attitude indicator.
        val center = Offset(geometry.lensCenterX(eye) * size.width, geometry.lensCenterY() * size.height)
        val gap = 7.dp.toPx()
        val arm = 16.dp.toPx()
        val stroke = 2.5.dp.toPx()
        drawLine(Horizon.Copper, center - Offset(arm, 0f), center - Offset(gap, 0f), stroke)
        drawLine(Horizon.Copper, center + Offset(gap, 0f), center + Offset(arm, 0f), stroke)
        drawLine(Horizon.Copper, center + Offset(0f, gap), center + Offset(0f, arm * 0.7f), stroke)
    }

    private fun DrawScope.screen(eye: Eye, tanX: Float, tanY: Float): Offset {
        geometry.toScreen(eye, tanX, tanY, point)
        return Offset(point[0] * size.width, (1f - point[1]) * size.height)
    }

    /** Menarik garis lurus di ruang pandang; di layar garis itu melengkung mengikuti lensa. */
    private fun DrawScope.polygon(eye: Eye, corners: List<Offset>): Path {
        val path = Path()
        corners.forEachIndexed { i, from ->
            val to = corners[(i + 1) % corners.size]
            for (step in 0 until EDGE_STEPS) {
                val t = step / EDGE_STEPS.toFloat()
                val p = screen(eye, from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t)
                if (path.isEmpty) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
        }
        path.close()
        return path
    }

    private fun corners(eye: Eye): List<Offset> {
        val f = geometry.frustum(eye)
        return listOf(
            Offset(-f.left, -f.bottom), Offset(f.right, -f.bottom), Offset(f.right, f.top), Offset(-f.left, f.top),
        )
    }

    private fun DrawScope.outline(eye: Eye) = polygon(eye, corners(eye))

    /** Bagian bidang pandang yang berada di bawah cakrawala (potong persegi dengan satu setengah-bidang). */
    private fun DrawScope.groundPath(eye: Eye): Path {
        fun elevation(p: Offset) = matrix[1] * p.x + matrix[5] * p.y - matrix[9]
        val input = corners(eye)
        val kept = buildList {
            input.forEachIndexed { i, a ->
                val b = input[(i + 1) % input.size]
                val ea = elevation(a)
                val eb = elevation(b)
                if (ea <= 0f) add(a)
                if ((ea < 0f) != (eb < 0f)) add(a + (b - a) * (ea / (ea - eb)))
            }
        }
        return if (kept.size < 3) Path() else polygon(eye, kept)
    }

    private fun DrawScope.gridPath(eye: Eye, above: Boolean): Path {
        val path = Path()
        val sign = if (above) 1f else -1f
        for (longitude in 0 until 360 step 15) {
            addLine(path, eye, 13) { i -> direction(longitude.toFloat(), sign * i * 6f) }
        }
        for (latitude in 15..75 step 15) path.addPath(parallel(eye, sign * latitude))
        return path
    }

    private fun DrawScope.parallel(eye: Eye, latitude: Float) =
        Path().also { path -> addLine(path, eye, 73) { i -> direction(i * 5f, latitude) } }

    private inline fun DrawScope.addLine(path: Path, eye: Eye, count: Int, at: (Int) -> FloatArray) {
        var drawing = false
        for (i in 0 until count) {
            val d = at(i)
            val p = project(eye, d[0], d[1], d[2])
            if (p == null) {
                drawing = false
            } else {
                if (drawing) path.lineTo(p.x, p.y) else path.moveTo(p.x, p.y)
                drawing = true
            }
        }
    }

    private fun direction(longitude: Float, latitude: Float): FloatArray {
        val lon = longitude * PI.toFloat() / 180f
        val lat = latitude * PI.toFloat() / 180f
        return floatArrayOf(sin(lon) * cos(lat), sin(lat), -cos(lon) * cos(lat))
    }

    /** Arah dunia -> titik layar, atau null bila berada di belakang atau jauh di luar pandangan. */
    private fun DrawScope.project(eye: Eye, x: Float, y: Float, z: Float): Offset? {
        val hx = matrix[0] * x + matrix[1] * y + matrix[2] * z
        val hy = matrix[4] * x + matrix[5] * y + matrix[6] * z
        val hz = matrix[8] * x + matrix[9] * y + matrix[10] * z
        if (hz > -0.2f) return null
        return screen(eye, hx / -hz, hy / -hz)
    }

    private companion object {
        const val EDGE_STEPS = 12
    }
}
