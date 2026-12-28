package com.vrbox.otgplayer.data

import com.vrbox.otgplayer.sensor.Quaternion
import com.vrbox.otgplayer.vr.VideoProjection
import com.vrbox.otgplayer.vr.ViewerPreset
import com.vrbox.otgplayer.vr.ViewerProfile

data class AppSettings(
    val invertPitch: Boolean = false,
    val invertYaw: Boolean = false,
    val invertRoll: Boolean = false,
    /** Kebalikan kemiringan sensor ESP32 terhadap headset, hasil tombol Kalibrasi. */
    val sensorMount: Quaternion = Quaternion.Identity,
    val lowPassAlpha: Float = DEFAULT_LOW_PASS_ALPHA,
    val projection: VideoProjection = VideoProjection.MONO,
    val splitScreenByDefault: Boolean = true,
    val viewer: ViewerPreset = ViewerPreset.YOUTUBE,
    val customViewer: ViewerProfile = ViewerPreset.VR_BOX.profile!!,
    val ipdOffsetMm: Float = 0f,
    val debugHud: Boolean = false,
) {
    val viewerProfile: ViewerProfile get() = viewer.profile ?: customViewer

    companion object {
        const val DEFAULT_LOW_PASS_ALPHA = 0.15f
        val LOW_PASS_RANGE = 0.02f..0.6f
        val IPD_RANGE_MM = -8f..8f
    }
}
