package com.vrbox.otgplayer.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.view.Display
import android.view.Surface
import com.vrbox.otgplayer.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlin.math.exp

enum class SensorSource(val label: String) {
    USB_ESP32("USB OTG ESP32"),
    BUILT_IN("Gyroscope Bawaan"),
    VIRTUAL("Virtual Gyroscope"),
}

data class SensorTelemetry(
    val source: SensorSource = SensorSource.VIRTUAL,
    val detail: String = "Menunggu data sensor",
    val angles: HeadAngles = HeadAngles.Zero,
    val sampleRateHz: Int = 0,
    /** True bila yaw hanya bisa diatur dengan menggeser jari (HP tanpa gyroscope dan magnetometer). */
    val yawNeedsTouch: Boolean = false,
)

/**
 * Satu-satunya pintu masuk data arah kepala. Setiap kali diminta, manajer ini memilih sumber dengan
 * prioritas tertinggi yang datanya masih segar:
 *
 * 1. ESP32 + MPU-6050 lewat USB OTG
 * 2. Rotation Vector / Gyroscope bawaan HP
 * 3. Virtual Gyroscope: accelerometer + magnetometer, atau accelerometer + geser jari
 *
 * Bila sumber berganti di tengah pemutaran, arah pandang yaw dipertahankan supaya gambar tidak meloncat.
 */
class SmartVrSensorManager(
    context: Context,
    private val settings: SettingsRepository,
) {
    private enum class PhoneMode(val source: SensorSource, val detail: String) {
        ROTATION_VECTOR(SensorSource.BUILT_IN, "Rotation Vector"),
        GYROSCOPE(SensorSource.BUILT_IN, "Gyroscope + accelerometer"),
        ACCEL_MAGNET(SensorSource.VIRTUAL, "Accelerometer + magnetometer"),
        ACCEL_TOUCH(SensorSource.VIRTUAL, "Accelerometer + geser jari untuk yaw"),
        TOUCH_ONLY(SensorSource.VIRTUAL, "HP tanpa sensor gerak, geser jari untuk yaw"),
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val displayManager = context.getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sensorThread = HandlerThread("vr-sensors").apply { start() }
    private val sensorHandler = Handler(sensorThread.looper)

    private val usb = UsbOtgSerial(context, scope, ::onUsbAngles)
    val usbStatus: StateFlow<UsbStatus> = usb.status

    private val _telemetry = MutableStateFlow(SensorTelemetry())
    val telemetry: StateFlow<SensorTelemetry> = _telemetry.asStateFlow()
    private var telemetryJob: Job? = null

    @Volatile
    private var displayRotation = Surface.ROTATION_0

    // --- Dilindungi oleh `lock`: ditulis thread sensor dan USB, dibaca thread OpenGL dan UI. ---
    private val lock = Any()
    private var phoneMode = PhoneMode.TOUCH_ONLY
    private var phoneTarget: Quaternion? = null
    private var usbTarget: Quaternion? = null
    private var usbLastNanos = 0L
    private var usbUnmounted = Quaternion.Identity
    private var smoothed: Quaternion? = null
    private var smoothedSource: SensorSource? = null
    private var lastFrameNanos = 0L
    private var yawOffset = 0f
    private var output = Quaternion.Identity
    private var usbSamples = 0
    private var phoneSamples = 0

    // --- Hanya disentuh thread sensor. ---
    private val accelerometerFilter = LowPassFilter()
    private val magnetometerFilter = LowPassFilter()
    private val gyroIntegrator = GyroIntegrator()
    private val rotationMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val rotationVector = FloatArray(4)
    private var lastGyroTimestamp = 0L

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (displayId == Display.DEFAULT_DISPLAY) readDisplayRotation()
        }
    }

    private val phoneListener = object : SensorEventListener {
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR -> onRotationVector(event.values)
                Sensor.TYPE_GYROSCOPE -> onGyroscope(event.values, event.timestamp)
                Sensor.TYPE_ACCELEROMETER -> onAccelerometer(event.values)
                Sensor.TYPE_MAGNETIC_FIELD ->
                    magnetometerFilter.update(event.values, settings.state.value.lowPassAlpha)
            }
        }
    }

    /** Mulai membaca sensor HP. Koneksi USB tidak ikut dihentikan oleh [stop] agar ESP32 tidak perlu init ulang. */
    fun start() {
        if (telemetryJob?.isActive == true) return
        readDisplayRotation()
        displayManager.registerDisplayListener(displayListener, Handler(Looper.getMainLooper()))
        registerPhoneSensors()
        telemetryJob = scope.launch(Dispatchers.Default) { publishTelemetry() }
    }

    fun stop() {
        telemetryJob?.cancel()
        telemetryJob = null
        sensorManager.unregisterListener(phoneListener)
        displayManager.unregisterDisplayListener(displayListener)
    }

    fun release() {
        stop()
        usb.release()
        scope.cancel()
        sensorThread.quitSafely()
    }

    fun onHostResumed() = usb.onHostResumed()
    fun onHostPaused() = usb.onHostPaused()
    fun reconnectUsb() = usb.reconnect()

    /**
     * Arah kepala yang sudah dihaluskan untuk frame ini. Aman dipanggil dari thread mana pun;
     * faktor penghalus dihitung dari selisih waktu sehingga tidak bergantung pada frame rate.
     */
    fun headOrientation(nowNanos: Long = System.nanoTime()): Quaternion = synchronized(lock) {
        val source = activeSource(nowNanos)
        val target = if (source == SensorSource.USB_ESP32) usbTarget else phoneTarget
        if (target == null) return@synchronized output

        val previous = smoothed
        if (previous == null || smoothedSource != source) {
            // Sumber baru punya titik nol yaw sendiri: sambung dari arah pandang terakhir.
            yawOffset = output.heading() - target.heading()
            smoothed = target
            smoothedSource = source
        } else {
            val dt = ((nowNanos - lastFrameNanos) / 1e9f).coerceIn(0f, 0.25f)
            smoothed = previous.slerp(target, 1f - exp(-dt / smoothingSeconds(source)))
        }
        lastFrameNanos = nowNanos
        output = Quaternion.yaw(yawOffset) * smoothed!!
        output
    }

    /** Menjadikan arah pandang yaw saat ini sebagai arah depan. */
    fun recenter() = synchronized(lock) {
        yawOffset = -(smoothed?.heading() ?: 0f)
        smoothed?.let { output = Quaternion.yaw(yawOffset) * it }
        Unit
    }

    /**
     * Recenter, ditambah menolkan kemiringan tempel sensor ESP32 terhadap headset. Pitch dan roll
     * sensor bawaan HP tidak diubah karena sudah mengacu ke gravitasi.
     */
    fun calibrate() {
        val mount = synchronized(lock) {
            if (activeSource(System.nanoTime()) != SensorSource.USB_ESP32) return@synchronized null
            val level = Quaternion.yaw(usbUnmounted.heading())
            val inverseMount = (usbUnmounted.inverse() * level).normalized()
            usbTarget = level
            smoothed = level
            inverseMount
        }
        if (mount != null) settings.update { it.copy(sensorMount = mount) }
        recenter()
    }

    /** Geser jari horizontal: dipakai sebagai yaw saat HP tidak bisa mengukurnya sendiri. */
    fun addTouchYaw(degrees: Float) = synchronized(lock) {
        yawOffset += degrees
    }

    private fun activeSource(nowNanos: Long): SensorSource = when {
        usbTarget != null && nowNanos - usbLastNanos < USB_STALE_NANOS -> SensorSource.USB_ESP32
        else -> phoneMode.source
    }

    private fun smoothingSeconds(source: SensorSource) = when (source) {
        SensorSource.USB_ESP32 -> 0.045f
        SensorSource.BUILT_IN -> 0.012f
        SensorSource.VIRTUAL -> 0.06f
    }

    // region Prioritas 1: USB OTG

    private fun onUsbAngles(raw: HeadAngles) {
        val s = settings.state.value
        val unmounted = Quaternion.fromAngles(
            pitch = if (s.invertPitch) -raw.pitch else raw.pitch,
            yaw = if (s.invertYaw) -raw.yaw else raw.yaw,
            roll = if (s.invertRoll) -raw.roll else raw.roll,
        )
        synchronized(lock) {
            usbUnmounted = unmounted
            usbTarget = (unmounted * s.sensorMount).normalized()
            usbLastNanos = System.nanoTime()
            usbSamples++
        }
    }

    // endregion

    // region Prioritas 2 dan 3: sensor HP

    private fun registerPhoneSensors() {
        accelerometerFilter.reset()
        magnetometerFilter.reset()
        gyroIntegrator.reset()
        lastGyroTimestamp = 0L

        // Sebagian HP tanpa gyroscope tetap menyediakan Rotation Vector tiruan yang kasar. Di HP seperti
        // itu lebih baik memakai Virtual Gyroscope, karena low-pass-nya bisa diatur pengguna.
        val hasGyroscope = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val mode = when {
            hasGyroscope && listen(Sensor.TYPE_ROTATION_VECTOR, FAST_PERIOD_US) -> PhoneMode.ROTATION_VECTOR
            listen(Sensor.TYPE_GYROSCOPE, FAST_PERIOD_US) -> {
                listen(Sensor.TYPE_ACCELEROMETER, FAST_PERIOD_US)
                PhoneMode.GYROSCOPE
            }
            listen(Sensor.TYPE_ACCELEROMETER, SensorManager.SENSOR_DELAY_GAME) ->
                if (listen(Sensor.TYPE_MAGNETIC_FIELD, SensorManager.SENSOR_DELAY_GAME)) {
                    PhoneMode.ACCEL_MAGNET
                } else {
                    PhoneMode.ACCEL_TOUCH
                }
            else -> PhoneMode.TOUCH_ONLY
        }
        synchronized(lock) {
            phoneMode = mode
            phoneTarget = if (mode == PhoneMode.TOUCH_ONLY) Quaternion.Identity else null
            // Yaw hasil integrasi gyroscope mulai lagi dari nol, jadi harus disambung ulang.
            if (mode == PhoneMode.GYROSCOPE) smoothedSource = null
        }
    }

    private fun listen(type: Int, periodUs: Int): Boolean {
        val sensor = sensorManager.getDefaultSensor(type) ?: return false
        return sensorManager.registerListener(phoneListener, sensor, periodUs, sensorHandler)
    }

    private fun onRotationVector(values: FloatArray) {
        // Beberapa HP Samsung mengirim lebih dari 4 nilai, yang membuat fungsi sistem melempar exception.
        if (values.size > 4) {
            values.copyInto(rotationVector, endIndex = 4)
            SensorManager.getRotationMatrixFromVector(rotationMatrix, rotationVector)
        } else {
            SensorManager.getRotationMatrixFromVector(rotationMatrix, values)
        }
        publishPhone(remapToScreen())
    }

    private fun onGyroscope(rate: FloatArray, timestamp: Long) {
        val dt = if (lastGyroTimestamp == 0L) 0f else ((timestamp - lastGyroTimestamp) / 1e9f).coerceIn(0f, 0.1f)
        lastGyroTimestamp = timestamp
        val body = gyroIntegrator.onGyroscope(rate, dt)
        publishPhone(body * screenToBody(displayRotation))
    }

    private fun onAccelerometer(values: FloatArray) {
        val mode = synchronized(lock) { phoneMode }
        if (mode == PhoneMode.GYROSCOPE) {
            gyroIntegrator.onAccelerometer(values)
            return
        }
        accelerometerFilter.update(values, settings.state.value.lowPassAlpha)
        val a = accelerometerFilter.value
        if (mode == PhoneMode.ACCEL_MAGNET) {
            if (!magnetometerFilter.isReady) return
            // False saat HP jatuh bebas atau sejajar medan magnet: pertahankan arah terakhir.
            if (SensorManager.getRotationMatrix(rotationMatrix, null, a, magnetometerFilter.value)) {
                publishPhone(remapToScreen())
            }
        } else {
            publishPhone(screenTiltFromGravity(a, displayRotation))
        }
    }

    /** Memutar sumbu bodi HP ke sumbu layar, sesuai posisi landscape yang sedang dipakai. */
    private fun remapToScreen(): Quaternion {
        val (axisX, axisY) = when (displayRotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(rotationMatrix, axisX, axisY, remappedMatrix)
        return Quaternion.fromAndroidRotationMatrix(remappedMatrix)
    }

    private fun publishPhone(orientation: Quaternion) = synchronized(lock) {
        phoneTarget = orientation
        phoneSamples++
    }

    private fun readDisplayRotation() {
        displayRotation = displayManager.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
    }

    // endregion

    private suspend fun publishTelemetry() {
        var windowStart = System.nanoTime()
        var rate = 0
        synchronized(lock) {
            usbSamples = 0
            phoneSamples = 0
        }
        while (true) {
            delay(TELEMETRY_PERIOD_MS)
            val now = System.nanoTime()
            val angles = headOrientation(now).toAngles()
            val (source, mode) = synchronized(lock) {
                val source = activeSource(now)
                if (now - windowStart >= RATE_WINDOW_NANOS) {
                    val samples = if (source == SensorSource.USB_ESP32) usbSamples else phoneSamples
                    rate = (samples * 1e9 / (now - windowStart)).toInt()
                    usbSamples = 0
                    phoneSamples = 0
                    windowStart = now
                }
                source to phoneMode
            }
            val usbActive = source == SensorSource.USB_ESP32
            _telemetry.value = SensorTelemetry(
                source = source,
                detail = if (usbActive) "ESP32 + MPU-6050" else mode.detail,
                angles = angles,
                sampleRateHz = rate,
                yawNeedsTouch = !usbActive && (mode == PhoneMode.ACCEL_TOUCH || mode == PhoneMode.TOUCH_ONLY),
            )
        }
    }

    private companion object {
        const val USB_STALE_NANOS = 1_000_000_000L
        const val FAST_PERIOD_US = 10_000
        const val TELEMETRY_PERIOD_MS = 66L
        const val RATE_WINDOW_NANOS = 1_000_000_000L
    }
}
