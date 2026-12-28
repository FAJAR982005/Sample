package com.vrbox.otgplayer

import android.content.ActivityNotFoundException
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.material3.SnackbarHostState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.vrbox.otgplayer.remote.ScanServerQrButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.vrbox.otgplayer.ui.home.HomeScreen
import com.vrbox.otgplayer.ui.player.PlayerScreen
import com.vrbox.otgplayer.ui.settings.SettingsSheet
import com.vrbox.otgplayer.ui.theme.VRBoxTheme
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        setContent { VRBoxTheme { VRBoxApp(viewModel) } }
    }

    override fun onStart() {
        super.onStart()
        viewModel.sensors.start()
    }

    override fun onResume() {
        super.onResume()
        viewModel.sensors.onHostResumed()
    }

    override fun onPause() {
        viewModel.sensors.onHostPaused()
        super.onPause()
    }

    override fun onStop() {
        viewModel.sensors.stop()
        super.onStop()
    }
}

@Composable
private fun VRBoxApp(viewModel: MainViewModel) {
    val settings by viewModel.settings.state.collectAsStateWithLifecycle()
    val telemetry by viewModel.sensors.telemetry.collectAsStateWithLifecycle()

    val video = viewModel.video
    if (video != null) {
        PlayerScreen(
            video = video,
            sensors = viewModel.sensors,
            telemetry = telemetry,
            settings = settings,
            onSettingsChange = viewModel.settings::update,
            onBack = viewModel::closeVideo,
        )
        return
    }

    val usbStatus by viewModel.sensors.usbStatus.collectAsStateWithLifecycle()
    var showSettings by rememberSaveable { mutableStateOf(false) }
    val snackbarHost = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.openLocal(uri)
    }

    HomeScreen(
        telemetry = telemetry,
        usbStatus = usbStatus,
        settings = settings,
        orientation = remember(viewModel) { { viewModel.sensors.headOrientation() } },
        onPickVideo = {
            try {
                picker.launch(arrayOf("video/*"))
            } catch (_: ActivityNotFoundException) {
                scope.launch { snackbarHost.showSnackbar("HP ini tidak punya aplikasi pemilih file.") }
            }
        },
        onPlayUrl = viewModel::openUrl,
        onReconnectUsb = viewModel.sensors::reconnectUsb,
        onCalibrate = viewModel.sensors::calibrate,
        onOpenSettings = { showSettings = true },
        snackbarHost = snackbarHost,
        remoteSlot = {
            val remoteConnected by viewModel.remote.connected.collectAsStateWithLifecycle()
            val serverUrl by viewModel.remote.serverUrl.collectAsStateWithLifecycle()
            Surface(
                modifier = Modifier.fillMaxWidth().padding(top = 14.dp),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surface,
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (remoteConnected) "Terhubung ke Controller Windows" else "Kontrol Jarak Jauh (LAN)",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    if (serverUrl != null) {
                        Text(
                            text = serverUrl.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        ScanServerQrButton(
                            onUrlScanned = { url -> viewModel.remote.connect(url) },
                            label = if (remoteConnected) "Ganti Server" else "Scan QR Server",
                        )
                        if (remoteConnected) {
                            OutlinedButton(onClick = { viewModel.remote.disconnect() }) {
                                Text("Putuskan")
                            }
                        }
                    }
                }
            }
        },
    )
    if (showSettings) {
        SettingsSheet(settings, viewModel.settings::update, onDismiss = { showSettings = false })
    }
}
