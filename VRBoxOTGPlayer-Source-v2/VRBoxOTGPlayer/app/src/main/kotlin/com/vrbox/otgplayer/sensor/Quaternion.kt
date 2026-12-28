package com.vrbox.otgplayer.sensor

import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val DEG = (Math.PI / 180.0).toFloat()

/** Sudut kepala dalam derajat: pitch + = mendongak, yaw + = menoleh kanan, roll + = miring ke kanan. */
data class HeadAngles(val pitch: Float, val yaw: Float, val roll: Float) {
    companion object {
        val Zero = HeadAngles(0f, 0f, 0f)
    }
}

/**
 * Rotasi kepala -> dunia. Sistem koordinat mengikuti OpenGL: X ke kanan, Y ke atas, arah depan -Z.
 *
 * Seluruh sumber sensor diubah ke kuaternion supaya penghalusan tidak "berputar jauh" ketika yaw
 * melewati batas 180/-180 derajat.
 */
class Quaternion(val w: Float, val x: Float, val y: Float, val z: Float) {

    operator fun times(o: Quaternion) = Quaternion(
        w * o.w - x * o.x - y * o.y - z * o.z,
        w * o.x + x * o.w + y * o.z - z * o.y,
        w * o.y - x * o.z + y * o.w + z * o.x,
        w * o.z + x * o.y - y * o.x + z * o.w,
    )

    fun inverse() = Quaternion(w, -x, -y, -z)

    fun normalized(): Quaternion {
        val n = sqrt(w * w + x * x + y * y + z * z)
        return if (n < 1e-6f) Identity else Quaternion(w / n, x / n, y / n, z / n)
    }

    /** Interpolasi menuju [target] lewat jalur terpendek. */
    fun slerp(target: Quaternion, t: Float): Quaternion {
        var dot = w * target.w + x * target.x + y * target.y + z * target.z
        val sign = if (dot < 0f) -1f else 1f
        dot = abs(dot)
        val a: Float
        val b: Float
        if (dot > 0.9995f) {
            a = 1f - t
            b = t * sign
        } else {
            val theta = acos(dot)
            val s = sin(theta)
            a = sin((1f - t) * theta) / s
            b = sin(t * theta) / s * sign
        }
        return Quaternion(
            a * w + b * target.w,
            a * x + b * target.x,
            a * y + b * target.y,
            a * z + b * target.z,
        ).normalized()
    }

    /** Menulis matriks rotasi 4x4 column-major (format OpenGL). */
    fun toMatrix(out: FloatArray) {
        out[0] = 1f - 2f * (y * y + z * z)
        out[1] = 2f * (x * y + w * z)
        out[2] = 2f * (x * z - w * y)
        out[3] = 0f
        out[4] = 2f * (x * y - w * z)
        out[5] = 1f - 2f * (x * x + z * z)
        out[6] = 2f * (y * z + w * x)
        out[7] = 0f
        out[8] = 2f * (x * z + w * y)
        out[9] = 2f * (y * z - w * x)
        out[10] = 1f - 2f * (x * x + y * y)
        out[11] = 0f
        out[12] = 0f
        out[13] = 0f
        out[14] = 0f
        out[15] = 1f
    }

    // Komponen sumbu kepala di koordinat dunia.
    private val forwardX get() = -2f * (x * z + w * y)
    private val forwardY get() = -2f * (y * z - w * x)
    private val forwardZ get() = -(1f - 2f * (x * x + y * y))
    private val upX get() = 2f * (x * y - w * z)
    private val upY get() = 1f - 2f * (x * x + z * z)
    private val upZ get() = 2f * (y * z + w * x)
    private val rightY get() = 2f * (x * y + w * z)

    /**
     * Arah kompas pandangan dalam derajat (+ = kanan). Saat pandangan hampir tegak lurus ke atas atau
     * ke bawah, vektor "atas kepala" dipakai sebagai pengganti karena arah depan tidak terdefinisi.
     */
    fun heading(): Float {
        val fy = forwardY
        return if (abs(fy) < 0.98f) {
            atan2(forwardX, -forwardZ) / DEG
        } else {
            val s = if (fy > 0f) -1f else 1f
            atan2(s * upX, -s * upZ) / DEG
        }
    }

    fun toAngles() = HeadAngles(
        pitch = asin(forwardY.coerceIn(-1f, 1f)) / DEG,
        yaw = heading(),
        roll = atan2(-rightY, upY) / DEG,
    )

    companion object {
        val Identity = Quaternion(1f, 0f, 0f, 0f)

        /** Rotasi menoleh sebesar [degrees] (+ = kanan). */
        fun yaw(degrees: Float): Quaternion {
            val h = -degrees * DEG / 2f
            return Quaternion(cos(h), 0f, sin(h), 0f)
        }

        fun fromAngles(pitch: Float, yaw: Float, roll: Float): Quaternion {
            val p = pitch * DEG / 2f
            val r = -roll * DEG / 2f
            return yaw(yaw) *
                Quaternion(cos(p), sin(p), 0f, 0f) *
                Quaternion(cos(r), 0f, 0f, sin(r))
        }

        fun fromAxisAngle(ax: Float, ay: Float, az: Float, radians: Float): Quaternion {
            val s = sin(radians / 2f)
            return Quaternion(cos(radians / 2f), ax * s, ay * s, az * s)
        }

        /**
         * Mengubah matriks 3x3 row-major dari SensorManager (dunia: X timur, Y utara, Z atas) menjadi
         * kuaternion dengan dunia OpenGL (X timur, Y atas, -Z utara).
         */
        fun fromAndroidRotationMatrix(r: FloatArray): Quaternion {
            val m00 = r[0]; val m01 = r[1]; val m02 = r[2]
            val m10 = r[6]; val m11 = r[7]; val m12 = r[8]
            val m20 = -r[3]; val m21 = -r[4]; val m22 = -r[5]
            val trace = m00 + m11 + m22
            return when {
                trace > 0f -> {
                    val s = sqrt(trace + 1f) * 2f
                    Quaternion(s / 4f, (m21 - m12) / s, (m02 - m20) / s, (m10 - m01) / s)
                }
                m00 > m11 && m00 > m22 -> {
                    val s = sqrt(1f + m00 - m11 - m22) * 2f
                    Quaternion((m21 - m12) / s, s / 4f, (m01 + m10) / s, (m02 + m20) / s)
                }
                m11 > m22 -> {
                    val s = sqrt(1f + m11 - m00 - m22) * 2f
                    Quaternion((m02 - m20) / s, (m01 + m10) / s, s / 4f, (m12 + m21) / s)
                }
                else -> {
                    val s = sqrt(1f + m22 - m00 - m11) * 2f
                    Quaternion((m10 - m01) / s, (m02 + m20) / s, (m12 + m21) / s, s / 4f)
                }
            }.normalized()
        }
    }
}
