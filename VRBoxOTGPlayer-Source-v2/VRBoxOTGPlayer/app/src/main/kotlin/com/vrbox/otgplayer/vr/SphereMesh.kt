package com.vrbox.otgplayer.vr

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Bola UV yang dilihat dari dalam. Tengah gambar equirectangular berada di arah depan (-Z), dan
 * urutan segitiganya berlawanan jarum jam bila dilihat dari pusat bola.
 */
object SphereMesh {
    private const val COLUMNS = 128
    private const val ROWS = 64
    private const val RADIUS = 10f

    /** x, y, z, u, v per titik. v = 0 di tepi atas gambar. */
    val vertices: FloatArray = FloatArray((COLUMNS + 1) * (ROWS + 1) * 5).also { out ->
        var i = 0
        for (row in 0..ROWS) {
            val v = row / ROWS.toFloat()
            val latitude = (0.5 - v) * PI
            for (col in 0..COLUMNS) {
                val u = col / COLUMNS.toFloat()
                val longitude = (u - 0.5) * 2.0 * PI
                out[i++] = (RADIUS * sin(longitude) * cos(latitude)).toFloat()
                out[i++] = (RADIUS * sin(latitude)).toFloat()
                out[i++] = (-RADIUS * cos(longitude) * cos(latitude)).toFloat()
                out[i++] = u
                out[i++] = v
            }
        }
    }

    val indices: ShortArray = gridIndices(COLUMNS, ROWS)
}
