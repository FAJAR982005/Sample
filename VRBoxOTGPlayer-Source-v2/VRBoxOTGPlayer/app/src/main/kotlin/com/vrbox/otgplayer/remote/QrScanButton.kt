package com.vrbox.otgplayer.remote

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

/**
 * Tombol Jetpack Compose untuk memindai QR Code URL WebSocket dari Dashboard Windows.
 * Saat QR berhasil dipindai, callback `onUrlScanned` akan menerima string seperti:
 * `ws://192.168.1.10:8080/ws`
 */
@Composable
fun ScanServerQrButton(
    onUrlScanned: (String) -> Unit,
    label: String = "Scan QR Server",
) {
    val launcher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents?.trim() ?: return@rememberLauncherForActivityResult
        if (contents.startsWith("ws://") || contents.startsWith("wss://")) {
            onUrlScanned(contents)
        }
    }

    Button(onClick = {
        val options = ScanOptions().apply {
            setDesiredBarcodeFormats(ScanOptions.QR_CODE)
            setPrompt("Arahkan kamera ke QR Code di Dashboard VRBox Controller")
            setBeepEnabled(true)
            setOrientationLocked(false)
        }
        launcher.launch(options)
    }) {
        Text(label)
    }
}
