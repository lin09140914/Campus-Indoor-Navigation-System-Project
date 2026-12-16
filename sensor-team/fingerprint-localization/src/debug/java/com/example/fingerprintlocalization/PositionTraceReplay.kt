package com.example.fingerprintlocalization

import android.content.Context
import java.io.File

/** Replays the `raw` Wi-Fi observations from one Sensor Team trace through the real matcher. */
class PositionTraceReplay private constructor(
    val signalCount: Int,
    val recordedX: Double,
    val recordedZ: Double,
    val recordedAtUtc: String,
    private val provider: PositionProvider,
) {
    suspend fun getCurrentPosition(): PositionResult = provider.getCurrentPosition()

    companion object {
        fun fromCsv(context: Context, csv: String): PositionTraceReplay =
            fromCsv(csv) { loadFingerprintDataset(context.applicationContext.assets) }

        internal fun fromCsv(csv: String, loadDataset: () -> FingerprintDataset): PositionTraceReplay {
            val trace = TraceInput(csv)
            require(trace.result("status") == "success") { "Trace has no successful recorded result" }
            val recordedX = trace.result("u").toDoubleOrNull()
            val recordedZ = trace.result("v").toDoubleOrNull()
            require(recordedX != null && recordedZ != null) { "Trace has no recorded coordinates" }
            return PositionTraceReplay(
                signalCount = trace.observations.size,
                recordedX = recordedX,
                recordedZ = recordedZ,
                recordedAtUtc = trace.result("started_at_utc"),
                provider = PositionProvider(scan = { WifiScan.Success(trace.observations) }, loadDataset = loadDataset),
            )
        }

        fun forOfflineTest(
            context: Context,
            csv: String,
            traceDirectory: File,
            onTraceWriteError: (Exception) -> Unit,
        ): PositionProvider = forOfflineTest(csv, traceDirectory, onTraceWriteError) {
            loadFingerprintDataset(context.applicationContext.assets)
        }

        internal fun forOfflineTest(
            csv: String,
            traceDirectory: File,
            onTraceWriteError: (Exception) -> Unit = {},
            loadDataset: () -> FingerprintDataset,
        ): PositionProvider {
            val observations = TraceInput(csv).observations
            return PositionProvider(
                scan = { WifiScan.Success(observations) },
                traceDirectory = traceDirectory,
                reportWriteError = onTraceWriteError,
                saveScanDiagnostics = false,
                loadDataset = loadDataset,
            )
        }
    }

    private class TraceInput(csv: String) {
        private val rows = csv.removePrefix("\uFEFF").lineSequence()
            .filter { it.isNotBlank() }
            .map { it.split(',') }
            .toList()
        private val header = requireNotNull(rows.firstOrNull()) { "Empty positioning trace" }

        private fun cell(row: List<String>, column: String): String {
            val index = header.indexOf(column)
            require(index >= 0) { "Missing trace column: $column" }
            return row.getOrNull(index).orEmpty()
        }

        private val resultRow = rows.drop(1).singleOrNull { cell(it, "row_type") == "result" }
        fun result(column: String) = cell(requireNotNull(resultRow) { "Expected one result row" }, column)

        val observations = rows.drop(1)
            .filter { cell(it, "row_type") == "raw" }
            .map { row ->
                val bssid = cell(row, "bssid")
                val rssi = cell(row, "rssi_dbm").toIntOrNull()
                require(bssid.isNotBlank() && rssi != null) { "Invalid raw Wi-Fi observation" }
                WifiObservation(bssid, rssi)
            }

        init {
            require(observations.isNotEmpty()) { "Trace has no raw Wi-Fi observations" }
            require(result("raw_count").toIntOrNull() == observations.size) {
                "Raw Wi-Fi observation count does not match the recorded result"
            }
        }
    }
}
