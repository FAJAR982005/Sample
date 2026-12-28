package com.vrbox.otgplayer.sensor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class OrientationTest {
    private fun assertAngles(pitch: Float, yaw: Float, roll: Float, q: Quaternion, tolerance: Float = 0.05f) {
        val a = q.toAngles()
        assertEquals("pitch", pitch, a.pitch, tolerance)
        assertEquals("yaw", yaw, a.yaw, tolerance)
        assertEquals("roll", roll, a.roll, tolerance)
    }

    /** Titik dunia yang terlihat tepat di depan mata. */
    private fun forward(q: Quaternion): FloatArray {
        val m = FloatArray(16).also(q::toMatrix)
        return floatArrayOf(-m[8], -m[9], -m[10])
    }

    @Test
    fun `sudut bolak-balik lewat kuaternion tidak berubah`() {
        for (p in listOf(-70f, -20f, 0f, 45f)) for (y in listOf(-170f, -60f, 0f, 90f, 179f)) for (r in listOf(-80f, 0f, 35f)) {
            assertAngles(p, y, r, Quaternion.fromAngles(p, y, r))
        }
    }

    @Test
    fun `mendongak mengarah ke atas dan menoleh kanan mengarah ke X positif`() {
        assertTrue(forward(Quaternion.fromAngles(30f, 0f, 0f))[1] > 0.49f)
        assertTrue(forward(Quaternion.fromAngles(0f, 90f, 0f))[0] > 0.99f)
    }

    @Test
    fun `penghalusan melewati batas 180 derajat lewat jalur pendek`() {
        val mid = Quaternion.fromAngles(0f, 175f, 0f).slerp(Quaternion.fromAngles(0f, -175f, 0f), 0.5f)
        assertEquals(180f, abs(mid.heading()), 0.1f)
    }

    @Test
    fun `heading tetap stabil saat menatap lurus ke bawah`() {
        assertEquals(40f, Quaternion.fromAngles(-89f, 40f, 0f).heading(), 0.5f)
        assertEquals(40f, Quaternion.fromAngles(89f, 40f, 0f).heading(), 0.5f)
    }

    @Test
    fun `matriks Android menghadap utara menjadi arah depan OpenGL`() {
        // Layar tegak menghadap pengguna di selatan: X layar = timur, Y layar = atas, Z layar = selatan.
        val north = floatArrayOf(1f, 0f, 0f, 0f, 0f, -1f, 0f, 1f, 0f)
        assertAngles(0f, 0f, 0f, Quaternion.fromAndroidRotationMatrix(north))
        // Menghadap timur: X layar = selatan, Z layar = barat.
        val east = floatArrayOf(0f, 0f, -1f, -1f, 0f, 0f, 0f, 1f, 0f)
        assertAngles(0f, 90f, 0f, Quaternion.fromAndroidRotationMatrix(east))
    }

    @Test
    fun `gravitasi saja memberi pitch dan roll yang benar`() {
        assertAngles(0f, 0f, 0f, tiltFromGravity(0f, 9.81f, 0f))
        assertAngles(-90f, 0f, 0f, tiltFromGravity(0f, 0f, 9.81f).let { Quaternion.fromAngles(it.toAngles().pitch, 0f, 0f) })
        // Miring kanan 30 derajat: gravitasi menarik ke sisi kanan layar.
        assertAngles(0f, 0f, 30f, tiltFromGravity(-4.905f, 8.496f, 0f))
    }

    @Test
    fun `gambar tidak terbalik pada kedua posisi landscape`() {
        // ROTATION_90: sisi kanan HP di atas. ROTATION_270: sisi kiri HP di atas.
        for ((rotation, x) in listOf(1 to 9.81f, 3 to -9.81f)) {
            val upright = floatArrayOf(x, 0f, 0f)
            assertAngles(0f, 0f, 0f, screenTiltFromGravity(upright, rotation))
            assertAngles(30f, 0f, 0f, screenTiltFromGravity(floatArrayOf(x * 0.866f, 0f, -4.905f), rotation))

            val gyro = GyroIntegrator()
            gyro.onAccelerometer(upright)
            val body = gyro.onGyroscope(floatArrayOf(0f, 0f, 0f), 0.01f)
            assertAngles(0f, 0f, 0f, body * screenToBody(rotation))
        }
    }

    @Test
    fun `integrasi gyroscope mengikuti putaran dan pitch dikoreksi gravitasi`() {
        val gyro = GyroIntegrator()
        gyro.onAccelerometer(floatArrayOf(0f, 9.81f, 0f))
        var q = Quaternion.Identity
        // Putar 90 derajat ke kanan (sekitar -Y) dalam 1 detik.
        repeat(100) { q = gyro.onGyroscope(floatArrayOf(0f, -(Math.PI / 2).toFloat(), 0f), 0.01f) }
        assertAngles(0f, 90f, 0f, q, tolerance = 0.5f)
        // Gyroscope diam dengan bias, gravitasi menahan pitch agar tidak hanyut.
        repeat(2000) { q = gyro.onGyroscope(floatArrayOf(0.01f, 0f, 0f), 0.01f) }
        assertEquals(0f, q.toAngles().pitch, 1.2f)
    }

    @Test
    fun `low-pass filter memakai sampel pertama lalu mendekat bertahap`() {
        val f = LowPassFilter()
        f.update(floatArrayOf(1f, 0f, 0f), 0.15f)
        assertEquals(1f, f.value[0], 0f)
        f.update(floatArrayOf(2f, 0f, 0f), 0.15f)
        assertEquals(1.15f, f.value[0], 1e-5f)
    }
}
