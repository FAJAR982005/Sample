package com.vrbox.otgplayer.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.vrbox.otgplayer.sensor.Quaternion
import com.vrbox.otgplayer.vr.VideoProjection
import com.vrbox.otgplayer.vr.ViewerPreset
import com.vrbox.otgplayer.vr.ViewerProfile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.updateAndGet

/** Menyimpan pengaturan di SharedPreferences dan menyiarkan setiap perubahan. */
class SettingsRepository(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(prefs.read())
    val state: StateFlow<AppSettings> = _state.asStateFlow()

    fun update(change: (AppSettings) -> AppSettings) {
        prefs.write(_state.updateAndGet(change))
    }

    private fun SharedPreferences.read(): AppSettings {
        val d = AppSettings()
        val c = d.customViewer
        return AppSettings(
            invertPitch = getBoolean("invertPitch", d.invertPitch),
            invertYaw = getBoolean("invertYaw", d.invertYaw),
            invertRoll = getBoolean("invertRoll", d.invertRoll),
            sensorMount = Quaternion(
                getFloat("mountW", 1f),
                getFloat("mountX", 0f),
                getFloat("mountY", 0f),
                getFloat("mountZ", 0f),
            ).normalized(),
            lowPassAlpha = getFloat("lowPassAlpha", d.lowPassAlpha),
            projection = enumOr("projection", d.projection),
            splitScreenByDefault = getBoolean("splitScreen", d.splitScreenByDefault),
            viewer = enumOr("viewer", d.viewer),
            customViewer = ViewerProfile(
                screenToLensMm = getFloat("customScreenToLens", c.screenToLensMm),
                interLensMm = getFloat("customInterLens", c.interLensMm),
                k1 = getFloat("customK1", c.k1),
                k2 = getFloat("customK2", c.k2),
                fovDeg = getFloat("customFov", c.fovDeg),
                verticalOffsetMm = getFloat("customVertical", c.verticalOffsetMm),
            ),
            ipdOffsetMm = getFloat("ipdOffset", d.ipdOffsetMm),
            debugHud = getBoolean("debugHud", d.debugHud),
        )
    }

    private fun SharedPreferences.write(s: AppSettings) = edit {
        putBoolean("invertPitch", s.invertPitch)
        putBoolean("invertYaw", s.invertYaw)
        putBoolean("invertRoll", s.invertRoll)
        putFloat("mountW", s.sensorMount.w)
        putFloat("mountX", s.sensorMount.x)
        putFloat("mountY", s.sensorMount.y)
        putFloat("mountZ", s.sensorMount.z)
        putFloat("lowPassAlpha", s.lowPassAlpha)
        putString("projection", s.projection.name)
        putBoolean("splitScreen", s.splitScreenByDefault)
        putString("viewer", s.viewer.name)
        putFloat("customScreenToLens", s.customViewer.screenToLensMm)
        putFloat("customInterLens", s.customViewer.interLensMm)
        putFloat("customK1", s.customViewer.k1)
        putFloat("customK2", s.customViewer.k2)
        putFloat("customFov", s.customViewer.fovDeg)
        putFloat("customVertical", s.customViewer.verticalOffsetMm)
        putFloat("ipdOffset", s.ipdOffsetMm)
        putBoolean("debugHud", s.debugHud)
    }

    private inline fun <reified T : Enum<T>> SharedPreferences.enumOr(key: String, default: T): T =
        getString(key, null)?.let { name -> enumValues<T>().find { it.name == name } } ?: default
}
