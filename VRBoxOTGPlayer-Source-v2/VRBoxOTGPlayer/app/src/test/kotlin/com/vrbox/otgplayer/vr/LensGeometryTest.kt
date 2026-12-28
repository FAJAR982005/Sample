package com.vrbox.otgplayer.vr

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.tan

class LensGeometryTest {
    // HP 6,5 inci, rasio 20:9.
    private val width = 0.150f
    private val height = 0.0675f

    private fun geometry(preset: ViewerPreset, ipd: Float = 0f) = LensGeometry(preset.profile!!, ipd, width, height)

    @Test
    fun `undistort adalah kebalikan distort`() {
        for (preset in ViewerPreset.entries) {
            val profile = preset.profile ?: continue
            val g = LensGeometry(profile, 0f, width, height)
            for (r in listOf(0f, 0.1f, 0.5f, 1f, 1.7f)) assertEquals(r, g.distort(g.undistort(r)), 1e-4f)
        }
    }

    @Test
    fun `sudut pandang Cardboard V1 dibatasi 40 derajat seperti di SDK`() {
        val f = geometry(ViewerPreset.YOUTUBE).frustum(Eye.LEFT)
        val limit = tan(Math.toRadians(40.0)).toFloat()
        assertEquals(limit, f.left, 1e-4f)
        assertEquals(limit, f.right, 1e-4f)
    }

    @Test
    fun `kedua mata saling cermin dan tidak melewati garis tengah`() {
        for (preset in ViewerPreset.entries) {
            if (preset.profile == null) continue
            val g = geometry(preset)
            val left = g.meshVertices(Eye.LEFT)
            val right = g.meshVertices(Eye.RIGHT)
            val n = LensGeometry.MESH_SIZE
            for (row in 0 until n) for (col in 0 until n) {
                val l = (row * n + col) * 4
                val r = (row * n + (n - 1 - col)) * 4
                assertEquals(left[l], -right[r], 1e-4f)
                assertEquals(left[l + 1], right[r + 1], 1e-4f)
                assertTrue("$preset melewati tengah: ${left[l]}", left[l] <= 1e-4f)
            }
        }
    }

    @Test
    fun `jala melengkung ke luar seperti tong`() {
        val g = geometry(ViewerPreset.YOUTUBE)
        val f = g.frustum(Eye.LEFT)
        val corner = FloatArray(2).also { g.toScreen(Eye.LEFT, -f.left, f.top, it) }
        val side = FloatArray(2).also { g.toScreen(Eye.LEFT, -f.left, 0f, it) }
        val top = FloatArray(2).also { g.toScreen(Eye.LEFT, 0f, f.top, it) }
        assertTrue("sisi lebih keluar daripada sudut", side[0] < corner[0])
        assertTrue("atas lebih keluar daripada sudut", top[1] > corner[1])
    }

    @Test
    fun `offset IPD menjauhkan kedua pusat gambar sebesar milimeter yang diminta`() {
        val base = geometry(ViewerPreset.VR_BOX)
        val wide = geometry(ViewerPreset.VR_BOX, ipd = 4f)
        fun gapMm(g: LensGeometry) = (g.lensCenterX(Eye.RIGHT) - g.lensCenterX(Eye.LEFT)) * width * 1000f
        assertEquals(61f, gapMm(base), 0.01f)
        assertEquals(65f, gapMm(wide), 0.01f)
    }

    @Test
    fun `tanpa koreksi lensa mengisi penuh separuh layar`() {
        val g = geometry(ViewerPreset.FLAT)
        val f = g.frustum(Eye.LEFT)
        val a = FloatArray(2).also { g.toScreen(Eye.LEFT, -f.left, -f.bottom, it) }
        val b = FloatArray(2).also { g.toScreen(Eye.LEFT, f.right, f.top, it) }
        assertEquals(0f, a[0], 1e-3f)
        assertEquals(0f, a[1], 1e-3f)
        assertEquals(0.5f, b[0], 1e-3f)
        assertEquals(1f, b[1], 1e-3f)
    }

    @Test
    fun `tengah gambar 360 ada di depan dan kanan gambar ada di kanan`() {
        val v = SphereMesh.vertices
        fun at(u: Float, vv: Float): FloatArray {
            for (i in v.indices step 5) {
                if (abs(v[i + 3] - u) < 1e-6f && abs(v[i + 4] - vv) < 1e-6f) return v.copyOfRange(i, i + 3)
            }
            error("titik tidak ada")
        }
        assertTrue(at(0.5f, 0.5f)[2] < -9.9f)
        assertTrue(at(0.75f, 0.5f)[0] > 9.9f)
        assertTrue(at(0.5f, 0f)[1] > 9.9f)
    }

    @Test
    fun `mata kiri memakai separuh atas pada Over-Under dan separuh kiri pada Side-by-Side`() {
        val top = VideoProjection.OVER_UNDER.uvRect(Eye.LEFT)
        val bottom = VideoProjection.OVER_UNDER.uvRect(Eye.RIGHT)
        assertTrue(top.offsetV + top.scaleV < 0.5f)
        assertTrue(bottom.offsetV > 0.5f && bottom.offsetV + bottom.scaleV < 1f)
        val left = VideoProjection.SIDE_BY_SIDE.uvRect(Eye.LEFT)
        val right = VideoProjection.SIDE_BY_SIDE.uvRect(Eye.RIGHT)
        assertTrue(left.offsetU + left.scaleU < 0.5f)
        assertTrue(right.offsetU > 0.5f && right.offsetU + right.scaleU < 1f)
    }
}
