package com.vrbox.otgplayer.vr

/** Bagian gambar video yang dilihat satu mata, dalam 0..1 dengan titik asal kiri atas. */
class UvRect(val scaleU: Float, val scaleV: Float, val offsetU: Float, val offsetV: Float)

enum class VideoProjection(val label: String, val shortLabel: String) {
    MONO("360° 2D Equirectangular", "2D"),
    OVER_UNDER("360° 3D Over-Under (Top-Bottom)", "3D OU"),
    SIDE_BY_SIDE("360° 3D Side-by-Side", "3D SBS");

    fun uvRect(eye: Eye): UvRect = when (this) {
        MONO -> UvRect(1f, 1f, 0f, 0f)
        // Mata kiri memakai separuh atas.
        OVER_UNDER -> UvRect(1f, HALF, 0f, if (eye == Eye.LEFT) INSET else 0.5f + INSET)
        SIDE_BY_SIDE -> UvRect(HALF, 1f, if (eye == Eye.LEFT) INSET else 0.5f + INSET, 0f)
    }

    private companion object {
        // Menjauh sedikit dari garis tengah agar filter tekstur tidak mencampur gambar mata sebelah.
        const val INSET = 0.0004f
        const val HALF = 0.5f - 2f * INSET
    }
}
