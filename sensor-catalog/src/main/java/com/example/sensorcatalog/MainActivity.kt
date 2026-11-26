package com.example.sensorcatalog

import android.Manifest
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.example.sensorcatalog.capture.CaptureCoordinator
import com.example.sensorcatalog.capture.CaptureSummary
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val busy = mutableStateOf(false)
    private val status = mutableStateOf("Ready")
    private val outputPath = mutableStateOf<String?>(null)
    private val latestSummary = mutableStateOf<CaptureSummary?>(null)
    private var durationSeconds by mutableStateOf(10)
    private var pendingDurationMs = 10_000L

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        runCapture()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                SensorCatalogScreen(
                    busy = busy.value,
                    status = status.value,
                    outputPath = outputPath.value,
                    summary = latestSummary.value,
                    durationSeconds = durationSeconds,
                    onDurationChange = { durationSeconds = it },
                    onCapture = { requestCapture(durationSeconds * 1_000L) },
                    onShare = ::shareLatestCapture,
                )
            }
        }
    }

    private fun requestCapture(durationMs: Long) {
        if (busy.value) return
        pendingDurationMs = durationMs
        val requested = buildList {
            addIfNotGranted(Manifest.permission.ACCESS_FINE_LOCATION)
            if (Build.VERSION.SDK_INT >= 33) addIfNotGranted(Manifest.permission.NEARBY_WIFI_DEVICES)
            val sensorManager = getSystemService(SENSOR_SERVICE) as? SensorManager
            val hasHeartRateSensor = sensorManager?.getSensorList(Sensor.TYPE_ALL)
                ?.any { it.type == Sensor.TYPE_HEART_RATE } == true
            if (hasHeartRateSensor && Build.VERSION.SDK_INT >= 23) {
                addIfNotGranted(Manifest.permission.BODY_SENSORS)
            }
        }
        if (requested.isEmpty()) runCapture(durationMs) else permissionLauncher.launch(requested.toTypedArray())
    }

    private fun MutableList<String>.addIfNotGranted(permission: String) {
        if (ContextCompat.checkSelfPermission(this@MainActivity, permission) != PackageManager.PERMISSION_GRANTED) {
            add(permission)
        }
    }

    private fun runCapture() {
        runCapture(pendingDurationMs)
    }

    private fun runCapture(durationMs: Long) {
        lifecycleScope.launch {
            busy.value = true
            status.value = "Starting capture…"
            latestSummary.value = null
            try {
                val summary = CaptureCoordinator(applicationContext).capture(durationMs) { stage ->
                    runOnUiThread { status.value = stage }
                }
                latestSummary.value = summary
                outputPath.value = summary.files.directory.absolutePath
                status.value = "Capture complete: ${summary.sensorCount} sensors, ${summary.sampleCount} readings, " +
                    "${summary.wifiAccessPointCount} Wi-Fi results, ${summary.rttResultCount} RTT measurements."
            } catch (error: Exception) {
                status.value = "Capture failed: ${error.message ?: error.javaClass.simpleName}"
            } finally {
                busy.value = false
            }
        }
    }

    private fun shareLatestCapture() {
        val files = latestSummary.value?.files?.all?.filter(File::exists).orEmpty()
        if (files.isEmpty()) {
            status.value = "No completed CSV capture is available to share."
            return
        }
        val uris = ArrayList<Uri>(files.map { file ->
            FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        })
        val shareIntent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = "text/csv"
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = ClipData.newUri(contentResolver, "Sensor catalog CSV files", uris.first()).apply {
                uris.drop(1).forEach { addItem(ClipData.Item(it)) }
            }
        }
        startActivity(Intent.createChooser(shareIntent, "Export sensor catalog CSV files"))
    }
}

@Composable
private fun SensorCatalogScreen(
    busy: Boolean,
    status: String,
    outputPath: String?,
    summary: CaptureSummary?,
    durationSeconds: Int,
    onDurationChange: (Int) -> Unit,
    onCapture: () -> Unit,
    onShare: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Sensor Catalog", style = MaterialTheme.typography.headlineMedium)
        Text("Collects device sensor readings, nearby Wi-Fi identifiers and RSSI, and available Wi-Fi RTT measurements. CSV files stay on this device until you choose to share them.")
        Text("Sensor sample duration: $durationSeconds seconds")
        Slider(
            value = durationSeconds.toFloat(),
            onValueChange = { onDurationChange(it.roundToInt()) },
            valueRange = 1f..30f,
            steps = 28,
            enabled = !busy,
        )
        Button(onClick = onCapture, enabled = !busy) {
            Text(if (busy) "Capturing…" else "Capture device data")
        }
        if (busy) CircularProgressIndicator()
        Text(status)
        outputPath?.let { Text("Output: $it", style = MaterialTheme.typography.bodySmall) }
        if (summary != null) Button(onClick = onShare) { Text("Share four CSV files") }
    }
}
