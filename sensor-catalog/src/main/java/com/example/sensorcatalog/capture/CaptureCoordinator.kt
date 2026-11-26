package com.example.sensorcatalog.capture

import android.content.Context
import android.hardware.SensorManager
import android.os.Environment
import com.example.sensorcatalog.data.CaptureFiles
import com.example.sensorcatalog.data.CsvCaptureStore
import com.example.sensorcatalog.data.SensorInventoryRecord
import com.example.sensorcatalog.data.SensorSampleRecord
import com.example.sensorcatalog.data.WifiRttRecord
import com.example.sensorcatalog.data.WifiScanRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class CaptureSummary(
    val files: CaptureFiles,
    val sensorCount: Int,
    val sampleCount: Int,
    val wifiAccessPointCount: Int,
    val rttResultCount: Int,
)

class CaptureCoordinator(private val context: Context) {
    suspend fun capture(
        durationMs: Long = SensorCollector.DEFAULT_DURATION_MS,
        onStage: (String) -> Unit = {},
    ): CaptureSummary = withContext(Dispatchers.IO) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        onStage("Reading sensor inventory and samples…")
        val sensorCapture = if (sensorManager == null) {
            SensorCapture(
                listOf(SensorInventoryRecord("UNSUPPORTED", "SensorManager is unavailable")),
                listOf(SensorSampleRecord("UNSUPPORTED", "SensorManager is unavailable")),
            )
        } else {
            runCatching { SensorCollector(sensorManager).capture(durationMs) }.getOrElse { error ->
                SensorCapture(
                    listOf(SensorInventoryRecord("READ_ERROR", error.message ?: "Sensor capture failed")),
                    listOf(SensorSampleRecord("READ_ERROR", error.message ?: "Sensor capture failed")),
                )
            }
        }

        onStage("Reading Wi-Fi scan results…")
        val wifiCapture = runCatching { WifiScanCollector(context).capture() }.getOrElse { error ->
            WifiScanCapture(
                listOf(WifiScanRecord("READ_ERROR", error.message ?: "Wi-Fi scan failed")),
                emptyList(),
                "READ_ERROR",
                error.message,
            )
        }

        onStage("Checking Wi-Fi RTT and ranging…")
        val rttRecords = runCatching { WifiRttCollector(context).capture(wifiCapture.scanResults) }.getOrElse { error ->
            listOf(WifiRttRecord("READ_ERROR", error.message ?: "RTT capture failed"))
        }

        onStage("Writing CSV files…")
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        val store = CsvCaptureStore(File(base, "sensor-catalog"))
        val files = store.createRunFiles()
        store.write(files, sensorCapture.inventory, sensorCapture.samples, wifiCapture.records, rttRecords)

        CaptureSummary(
            files = files,
            sensorCount = sensorCapture.inventory.count { it.status == "AVAILABLE" },
            sampleCount = sensorCapture.samples.count { it.status == "OK" },
            wifiAccessPointCount = wifiCapture.scanResults.size,
            rttResultCount = rttRecords.count { it.status == "OK" },
        )
    }

    companion object {
        val INVENTORY_HEADER get() = CsvCaptureStore.INVENTORY_HEADER
        val SAMPLE_HEADER get() = CsvCaptureStore.SAMPLE_HEADER
        val WIFI_HEADER get() = CsvCaptureStore.WIFI_HEADER
        val RTT_HEADER get() = CsvCaptureStore.RTT_HEADER
    }
}
