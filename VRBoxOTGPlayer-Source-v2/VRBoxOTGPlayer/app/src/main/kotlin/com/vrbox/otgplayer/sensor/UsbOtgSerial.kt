package com.vrbox.otgplayer.sensor

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException

sealed interface UsbStatus {
    data object NotSupported : UsbStatus
    data object Disconnected : UsbStatus
    data object AwaitingPermission : UsbStatus
    data object PermissionDenied : UsbStatus
    data object Connecting : UsbStatus
    data class Connected(val deviceName: String) : UsbStatus
    data class Failed(val message: String) : UsbStatus
}

/**
 * Koneksi serial ke ESP32 lewat USB OTG, langsung di atas Android USB Host API.
 *
 * Semua fungsi publik dipanggil dari main thread; membuka perangkat dan membaca data berjalan di
 * Dispatchers.IO. Hanya coroutine pembaca yang menutup koneksinya sendiri, sehingga file descriptor
 * tidak pernah ditutup saat bulkTransfer masih berjalan.
 */
class UsbOtgSerial(
    private val context: Context,
    private val scope: CoroutineScope,
    private val onAngles: (HeadAngles) -> Unit,
) {
    private enum class Chip { CP210X, CDC_ACM, OTHER }

    private class Candidate(
        val device: UsbDevice,
        val chip: Chip,
        val dataInterface: UsbInterface,
        val bulkIn: UsbEndpoint,
        val rank: Int,
    )

    private val usbManager = context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val _status = MutableStateFlow<UsbStatus>(
        if (usbManager == null) UsbStatus.NotSupported else UsbStatus.Disconnected,
    )
    val status: StateFlow<UsbStatus> = _status.asStateFlow()

    private var readerJob: Job? = null
    private var openDeviceName: String? = null
    private var hostResumed = false

    // Perangkat yang izinnya sudah pernah diminta, supaya dialog tidak muncul berulang-ulang.
    private var askedDeviceName: String? = null

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                // Status izin selalu dicek ulang ke UsbManager, bukan dipercaya dari isi intent.
                ACTION_USB_PERMISSION -> connect(mayAsk = false)
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> onAttached()
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device =
                        IntentCompat.getParcelableExtra(intent, UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
                    if (device == null || device.deviceName == openDeviceName) disconnect()
                    if (findCandidate() == null) _status.value = UsbStatus.Disconnected
                }
            }
        }
    }

    init {
        if (usbManager != null) {
            val filter = IntentFilter().apply {
                addAction(ACTION_USB_PERMISSION)
                addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
                addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            }
            // Siaran sistem USB tetap diterima oleh receiver yang tidak diekspor.
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    fun onHostResumed() {
        hostResumed = true
        connect(mayAsk = true)
    }

    fun onHostPaused() {
        hostResumed = false
    }

    /** Tombol "Hubungkan Ulang": tutup koneksi lama, cari perangkat lagi, dan boleh meminta izin lagi. */
    fun reconnect() {
        askedDeviceName = null
        disconnect()
        connect(mayAsk = true)
    }

    fun release() {
        disconnect()
        if (usbManager != null) context.unregisterReceiver(receiver)
    }

    private fun onAttached() {
        askedDeviceName = null
        val candidate = findCandidate() ?: return
        if (usbManager?.hasPermission(candidate.device) == true) {
            connect(mayAsk = false)
            return
        }
        // Android bisa menampilkan dialog "Buka VRBox saat perangkat ini terhubung?" miliknya sendiri,
        // yang sekaligus memberi izin. Beri waktu agar tidak ada dua dialog bertumpuk.
        scope.launch {
            delay(ATTACH_SETTLE_MS)
            if (hostResumed) connect(mayAsk = true) else askedDeviceName = candidate.device.deviceName
        }
    }

    private fun connect(mayAsk: Boolean) {
        val manager = usbManager ?: return
        val candidate = findCandidate()
        if (readerJob?.isActive == true) {
            if (candidate?.device?.deviceName == openDeviceName) return
            disconnect()
        }
        if (candidate == null) {
            _status.value = UsbStatus.Disconnected
            return
        }
        val name = candidate.device.deviceName
        when {
            manager.hasPermission(candidate.device) -> open(manager, candidate)
            mayAsk && askedDeviceName != name -> {
                askedDeviceName = name
                _status.value = UsbStatus.AwaitingPermission
                manager.requestPermission(candidate.device, permissionIntent())
            }
            else -> _status.value = UsbStatus.PermissionDenied
        }
    }

    private fun disconnect() {
        readerJob?.cancel()
        openDeviceName = null
        if (usbManager != null) _status.value = UsbStatus.Disconnected
    }

    private fun permissionIntent(): PendingIntent {
        // Intent harus eksplisit (setPackage): Android 14 menolak PendingIntent mutable yang implisit.
        // Mutable diperlukan karena sistem menambahkan EXTRA_DEVICE ke dalamnya.
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(context.packageName)
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        return PendingIntent.getBroadcast(context, 0, intent, flags)
    }

    private fun open(manager: UsbManager, candidate: Candidate) {
        val previous = readerJob
        openDeviceName = candidate.device.deviceName
        readerJob = scope.launch(Dispatchers.IO) {
            previous?.cancelAndJoin()
            report(UsbStatus.Connecting)
            var connection: UsbDeviceConnection? = null
            try {
                connection = manager.openDevice(candidate.device)
                    ?: throw IOException("Sistem menolak membuka perangkat USB")
                initialise(connection, candidate)
                report(UsbStatus.Connected(candidate.device.productName ?: "USB serial"))
                readLoop(connection, candidate.bulkIn)
            } catch (e: IOException) {
                report(UsbStatus.Failed(e.message ?: "Koneksi USB gagal"))
            } catch (e: SecurityException) {
                report(UsbStatus.PermissionDenied)
            } finally {
                connection?.releaseInterface(candidate.dataInterface)
                connection?.close()
            }
        }
    }

    /** Lewat main thread, sehingga pembaca yang sudah dibatalkan tidak bisa menimpa status terbaru. */
    private suspend fun report(status: UsbStatus) = withContext(Dispatchers.Main.immediate) {
        _status.value = status
    }

    private fun initialise(connection: UsbDeviceConnection, candidate: Candidate) {
        if (!connection.claimInterface(candidate.dataInterface, true)) {
            throw IOException("Interface USB sedang dipakai aplikasi lain")
        }
        when (candidate.chip) {
            Chip.CP210X -> {
                val index = candidate.dataInterface.id
                val baud = littleEndian(BAUD_RATE)
                connection.control(CP210X_WRITE, CP210X_IFC_ENABLE, 0x0001, index)
                connection.control(CP210X_WRITE, CP210X_SET_BAUDRATE, 0, index, baud)
                connection.control(CP210X_WRITE, CP210X_SET_LINE_CTL, 0x0800, index)
                // DTR dan RTS mati, supaya ESP32 tidak ter-reset atau masuk mode flash.
                connection.control(CP210X_WRITE, CP210X_SET_MHS, 0x0300, index)
            }
            Chip.CDC_ACM -> {
                // ESP32-S2/S3/C3 dengan USB bawaan memakai kelas CDC standar.
                val control = candidate.device.interfaces().find { it.interfaceClass == UsbConstants.USB_CLASS_COMM }
                    ?: throw IOException("Interface kontrol CDC tidak ditemukan")
                connection.claimInterface(control, true)
                val lineCoding = littleEndian(BAUD_RATE) + byteArrayOf(0, 0, 8)
                connection.control(CDC_WRITE, CDC_SET_LINE_CODING, 0, control.id, lineCoding)
                connection.control(CDC_WRITE, CDC_SET_CONTROL_LINES, 0, control.id)
            }
            Chip.OTHER -> Unit
        }
    }

    private suspend fun readLoop(connection: UsbDeviceConnection, bulkIn: UsbEndpoint) {
        val parser = AngleLineParser(onAngles)
        // Seukuran satu paket: data diteruskan begitu tiba, tidak menunggu buffer besar penuh.
        val buffer = ByteArray(bulkIn.maxPacketSize.coerceAtLeast(64))
        var quickFailures = 0
        while (currentCoroutineContext().isActive) {
            val started = System.nanoTime()
            val count = connection.bulkTransfer(bulkIn, buffer, buffer.size, READ_TIMEOUT_MS)
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            when {
                count > 0 -> {
                    quickFailures = 0
                    parser.feed(buffer, count)
                }
                // -1 berarti timeout biasa atau perangkat hilang; yang hilang gagal seketika.
                elapsedMs < READ_TIMEOUT_MS / 2 -> {
                    if (++quickFailures > MAX_QUICK_FAILURES) throw IOException("Koneksi USB terputus")
                    delay(10)
                }
                else -> quickFailures = 0
            }
        }
    }

    private fun findCandidate(): Candidate? =
        usbManager?.deviceList?.values?.mapNotNull(::toCandidate)?.minByOrNull { it.rank }

    private fun toCandidate(device: UsbDevice): Candidate? {
        for (usbInterface in device.interfaces()) {
            // Hanya kelas serial. Flashdisk dan printer juga punya Bulk IN/OUT, tetapi kelasnya lain.
            val isCdcData = usbInterface.interfaceClass == UsbConstants.USB_CLASS_CDC_DATA
            val isVendor = usbInterface.interfaceClass == UsbConstants.USB_CLASS_VENDOR_SPEC &&
                usbInterface.interfaceSubclass != ADB_SUBCLASS
            if (!isCdcData && !isVendor) continue

            val bulk = (0 until usbInterface.endpointCount)
                .map(usbInterface::getEndpoint)
                .filter { it.type == UsbConstants.USB_ENDPOINT_XFER_BULK }
            val bulkIn = bulk.find { it.direction == UsbConstants.USB_DIR_IN } ?: continue
            if (bulk.none { it.direction == UsbConstants.USB_DIR_OUT }) continue

            val isSiliconLabs = device.vendorId == VID_SILICON_LABS
            val chip = when {
                isSiliconLabs && isVendor -> Chip.CP210X
                isCdcData -> Chip.CDC_ACM
                else -> Chip.OTHER
            }
            val rank = when {
                isSiliconLabs && device.productId == PID_CP2102 -> 0
                chip == Chip.CP210X -> 1
                chip == Chip.CDC_ACM -> 2
                else -> 3
            }
            return Candidate(device, chip, usbInterface, bulkIn, rank)
        }
        return null
    }

    private fun UsbDevice.interfaces() = (0 until interfaceCount).map(::getInterface)

    private fun UsbDeviceConnection.control(type: Int, request: Int, value: Int, index: Int, data: ByteArray? = null) {
        val result = controlTransfer(type, request, value, index, data, data?.size ?: 0, CONTROL_TIMEOUT_MS)
        if (result < 0) throw IOException("Chip USB serial tidak merespons (0x${request.toString(16)})")
    }

    private fun littleEndian(value: Int) = ByteArray(4) { (value ushr (8 * it)).toByte() }

    private companion object {
        const val ACTION_USB_PERMISSION = "com.vrbox.otgplayer.USB_PERMISSION"

        const val VID_SILICON_LABS = 0x10C4
        const val PID_CP2102 = 0xEA60
        const val ADB_SUBCLASS = 0x42
        const val BAUD_RATE = 115_200

        const val CP210X_WRITE = 0x41
        const val CP210X_IFC_ENABLE = 0x00
        const val CP210X_SET_LINE_CTL = 0x03
        const val CP210X_SET_MHS = 0x07
        const val CP210X_SET_BAUDRATE = 0x1E

        const val CDC_WRITE = 0x21
        const val CDC_SET_LINE_CODING = 0x20
        const val CDC_SET_CONTROL_LINES = 0x22

        const val CONTROL_TIMEOUT_MS = 1_000
        const val READ_TIMEOUT_MS = 200
        const val MAX_QUICK_FAILURES = 20
        const val ATTACH_SETTLE_MS = 1_200L
    }
}
