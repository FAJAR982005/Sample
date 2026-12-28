package com.vrbox.otgplayer.vr

import android.content.Context

private const val METERS_PER_INCH = 0.0254f

/** Kerapatan piksel fisik layar, untuk mengubah milimeter lensa menjadi piksel. */
class ScreenDensity(private val xDpi: Float, private val yDpi: Float) {

    fun widthMeters(px: Int) = px / xDpi * METERS_PER_INCH
    fun heightMeters(px: Int) = px / yDpi * METERS_PER_INCH

    companion object {
        fun of(context: Context): ScreenDensity {
            val metrics = context.resources.displayMetrics
            val nominal = metrics.densityDpi.toFloat()
            // Sebagian HP murah melaporkan xdpi/ydpi asal-asalan; pakai densitas nominal kalau janggal.
            fun trusted(reported: Float) =
                if (reported in nominal * 0.5f..nominal * 1.8f) reported else nominal
            return ScreenDensity(trusted(metrics.xdpi), trusted(metrics.ydpi))
        }
    }
}
