package com.vrbox.otgplayer.vr

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt
import kotlin.math.tan

enum class Eye { LEFT, RIGHT }

/** Batas pandang satu mata dalam satuan tangen sudut, siap dipakai sebagai frustum dengan near = 1. */
class EyeFrustum(val left: Float, val right: Float, val bottom: Float, val top: Float) {
    val width get() = left + right
    val height get() = bottom + top
}

/**
 * Geometri pra-distorsi barrel, dengan rumus yang sama seperti Google Cardboard SDK
 * (`lens_distortion.cc` dan `distortion_mesh.cc`) yang dipakai mode Cardboard di YouTube.
 *
 * Gambar tiap mata dirender normal ke tekstur, lalu tekstur itu ditarik ke jala yang titik-titiknya
 * dimampatkan dengan kebalikan distorsi lensa. Lensa headset lalu meluruskannya kembali.
 */
class LensGeometry(
    private val profile: ViewerProfile,
    ipdOffsetMm: Float,
    screenWidthM: Float,
    screenHeightM: Float,
) {
    private val screenToLens = profile.screenToLensMm / 1000f
    private val interLens = ((profile.interLensMm + ipdOffsetMm) / 1000f).coerceIn(0.03f, screenWidthM * 0.9f)

    // Semua ukuran layar di bawah ini dalam satuan tangen sudut, relatif terhadap jarak lensa.
    private val screenWidth = screenWidthM / screenToLens
    private val screenHeight = screenHeightM / screenToLens
    private val lensY: Float
    private val leftFrustum: EyeFrustum
    private val rightFrustum: EyeFrustum

    init {
        val lensYM = profile.trayToLensMm?.let { it / 1000f - CARDBOARD_BORDER_M } ?: (screenHeightM / 2f)
        lensY = (lensYM + profile.verticalOffsetMm / 1000f)
            .coerceIn(screenHeightM * 0.3f, screenHeightM * 0.7f) / screenToLens

        val limit = tan(Math.toRadians(profile.fovDeg.toDouble())).toFloat()
        val outer = min(distort((screenWidthM - interLens) / 2f / screenToLens), limit)
        val inner = min(distort(interLens / 2f / screenToLens), limit)
        val bottom = min(distort(lensY), limit)
        val top = min(distort(screenHeight - lensY), limit)
        leftFrustum = EyeFrustum(left = outer, right = inner, bottom = bottom, top = top)
        rightFrustum = EyeFrustum(left = inner, right = outer, bottom = bottom, top = top)
    }

    fun frustum(eye: Eye) = if (eye == Eye.LEFT) leftFrustum else rightFrustum

    /** Posisi pusat lensa di layar, 0..1 dari kiri dan dari atas. */
    fun lensCenterX(eye: Eye) = lensX(eye) / screenWidth
    fun lensCenterY() = 1f - lensY / screenHeight

    /** Radius setelah melewati lensa: r (1 + k1 r^2 + k2 r^4). */
    fun distort(r: Float): Float {
        val r2 = r * r
        return r * (1f + r2 * (profile.k1 + r2 * profile.k2))
    }

    /** Kebalikan [distort]. Fungsi naik untuk koefisien >= 0 sehingga Newton selalu konvergen. */
    fun undistort(radius: Float): Float {
        if (radius < 1e-6f) return radius
        var r = radius
        repeat(20) {
            val r2 = r * r
            val slope = 1f + r2 * (3f * profile.k1 + 5f * r2 * profile.k2)
            val step = (distort(r) - radius) / slope
            r -= step
            if (abs(step) < 1e-6f) return r
        }
        return r
    }

    /**
     * Memetakan arah pandang (tangen sudut dari pusat lensa) ke posisi layar 0..1, dengan Y = 0 di
     * bawah. Hasil ditulis ke [out] mulai indeks [at].
     */
    fun toScreen(eye: Eye, tanX: Float, tanY: Float, out: FloatArray, at: Int = 0) {
        val radius = sqrt(tanX * tanX + tanY * tanY)
        val scale = if (radius < 1e-6f) 1f else undistort(radius) / radius
        out[at] = (tanX * scale + lensX(eye)) / screenWidth
        out[at + 1] = (tanY * scale + lensY) / screenHeight
    }

    /** Titik jala berurutan x, y (clip space -1..1) lalu u, v (0..1 pada tekstur mata). */
    fun meshVertices(eye: Eye): FloatArray {
        val f = frustum(eye)
        val out = FloatArray(MESH_SIZE * MESH_SIZE * 4)
        var i = 0
        for (row in 0 until MESH_SIZE) {
            for (col in 0 until MESH_SIZE) {
                val u = col / (MESH_SIZE - 1f)
                val v = row / (MESH_SIZE - 1f)
                toScreen(eye, u * f.width - f.left, v * f.height - f.bottom, out, i)
                out[i] = out[i] * 2f - 1f
                out[i + 1] = out[i + 1] * 2f - 1f
                out[i + 2] = u
                out[i + 3] = v
                i += 4
            }
        }
        return out
    }

    private fun lensX(eye: Eye): Float {
        val half = interLens / 2f / screenToLens
        return if (eye == Eye.LEFT) screenWidth / 2f - half else screenWidth / 2f + half
    }

    companion object {
        const val MESH_SIZE = 40
        private const val CARDBOARD_BORDER_M = 0.003f

        val meshIndices: ShortArray = gridIndices(MESH_SIZE - 1, MESH_SIZE - 1)
    }
}

/** Indeks segitiga untuk jala [cols] x [rows] kotak, titik tersusun baris demi baris. */
fun gridIndices(cols: Int, rows: Int): ShortArray {
    val out = ShortArray(cols * rows * 6)
    var i = 0
    for (row in 0 until rows) {
        for (col in 0 until cols) {
            val a = row * (cols + 1) + col
            val b = a + cols + 1
            out[i++] = a.toShort()
            out[i++] = b.toShort()
            out[i++] = (a + 1).toShort()
            out[i++] = (a + 1).toShort()
            out[i++] = b.toShort()
            out[i++] = (b + 1).toShort()
        }
    }
    return out
}
