package com.vrbox.otgplayer.sensor

import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.sqrt

/** Low-pass filter untuk vektor sensor 3 sumbu. Alpha kecil = lebih halus tetapi lebih lambat. */
class LowPassFilter {
    val value = FloatArray(3)
    var isReady = false
        private set

    fun update(input: FloatArray, alpha: Float) {
        if (!isReady) {
            input.copyInto(value, endIndex = 3)
            isReady = true
        } else {
            for (i in 0..2) value[i] += alpha * (input[i] - value[i])
        }
    }

    fun reset() {
        isReady = false
    }
}

/**
 * Menggabungkan gyroscope mentah dengan accelerometer, untuk HP yang punya TYPE_GYROSCOPE tetapi
 * tidak menyediakan TYPE_ROTATION_VECTOR. Gravitasi mengoreksi pitch/roll secara perlahan (Mahony).
 */
class GyroIntegrator {
    private var q: Quaternion? = null
    private val up = FloatArray(3)
    private var hasUp = false

    fun onAccelerometer(a: FloatArray) {
        val n = sqrt(a[0] * a[0] + a[1] * a[1] + a[2] * a[2])
        if (n < 1f) return
        for (i in 0..2) up[i] = a[i] / n
        hasUp = true
    }

    /** [rate] dalam rad/detik pada sumbu bodi HP. Hasil: orientasi bodi HP -> dunia. */
    fun onGyroscope(rate: FloatArray, dt: Float): Quaternion {
        val current = q ?: initial()
        var wx = rate[0]
        var wy = rate[1]
        var wz = rate[2]
        if (hasUp) {
            // Arah "atas" menurut estimasi saat ini, dilihat dari bodi HP.
            val c = current
            val vx = 2f * (c.x * c.y + c.w * c.z)
            val vy = 1f - 2f * (c.x * c.x + c.z * c.z)
            val vz = 2f * (c.y * c.z - c.w * c.x)
            wx += GRAVITY_GAIN * (up[1] * vz - up[2] * vy)
            wy += GRAVITY_GAIN * (up[2] * vx - up[0] * vz)
            wz += GRAVITY_GAIN * (up[0] * vy - up[1] * vx)
        }
        val speed = sqrt(wx * wx + wy * wy + wz * wz)
        val next = if (speed < 1e-6f) {
            current
        } else {
            (current * Quaternion.fromAxisAngle(wx / speed, wy / speed, wz / speed, speed * dt)).normalized()
        }
        q = next
        return next
    }

    fun reset() {
        q = null
        hasUp = false
    }

    private fun initial(): Quaternion =
        if (hasUp) tiltFromGravity(up[0], up[1], up[2]) else Quaternion.Identity

    private companion object {
        const val GRAVITY_GAIN = 0.6f
    }
}

/** Pitch dan roll dari arah gravitasi saja; yaw selalu 0 karena tidak bisa diketahui. */
fun tiltFromGravity(x: Float, y: Float, z: Float): Quaternion {
    val n = sqrt(x * x + y * y + z * z)
    if (n < 1e-3f) return Quaternion.Identity
    val toDeg = (180.0 / Math.PI).toFloat()
    val pitch = asin((-z / n).coerceIn(-1f, 1f)) * toDeg
    val roll = atan2(-x, y) * toDeg
    return Quaternion.fromAngles(pitch, 0f, roll)
}

/**
 * Sama seperti [tiltFromGravity], tetapi menerima accelerometer pada sumbu bodi HP dan [displayRotation]
 * (`Surface.ROTATION_*`). Pada ROTATION_90 sumbu X bodi menghadap ke atas; pada ROTATION_270 ke bawah.
 */
fun screenTiltFromGravity(body: FloatArray, displayRotation: Int): Quaternion = when (displayRotation) {
    1 -> tiltFromGravity(-body[1], body[0], body[2])
    2 -> tiltFromGravity(-body[0], -body[1], body[2])
    3 -> tiltFromGravity(body[1], -body[0], body[2])
    else -> tiltFromGravity(body[0], body[1], body[2])
}

/** Rotasi dari sumbu layar ke sumbu bodi HP untuk nilai `Surface.ROTATION_*`. */
fun screenToBody(displayRotation: Int): Quaternion =
    Quaternion.fromAxisAngle(0f, 0f, 1f, -displayRotation * (Math.PI / 2.0).toFloat())
