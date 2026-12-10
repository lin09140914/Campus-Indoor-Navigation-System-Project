package com.example.fingerprintlocalization

import android.content.Context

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
            val rows = csv.lineSequence()
                .filter { it.isNotBlank() }
                .map { it.trimEnd('\r').split(',') }
                .toList()
            require(rows.isNotEmpty()) { "Empty positioning trace" }
            val header = rows.first()
            fun cell(row: List<String>, column: String): String {
                val index = header.indexOf(column)
                require(index >= 0) { "Missing trace column: $column" }
                return row.getOrNull(index).orEmpty()
            }

            val observations = rows.drop(1)
                .filter { cell(it, "row_type") == "raw" }
                .map { row ->
                    val bssid = cell(row, "bssid")
                    val rssi = cell(row, "rssi_dbm").toIntOrNull()
                    require(bssid.isNotBlank() && rssi != null) { "Invalid raw Wi-Fi observation" }
                    WifiObservation(bssid, rssi)
                }
            require(observations.isNotEmpty()) { "Trace has no raw Wi-Fi observations" }

            val resultRow = rows.drop(1).single { cell(it, "row_type") == "result" }
            require(cell(resultRow, "status") == "success") { "Trace has no successful recorded result" }
            require(cell(resultRow, "raw_count").toIntOrNull() == observations.size) {
                "Raw Wi-Fi observation count does not match the recorded result"
            }
            val recordedX = cell(resultRow, "u").toDoubleOrNull()
            val recordedZ = cell(resultRow, "v").toDoubleOrNull()
            require(recordedX != null && recordedZ != null) { "Trace has no recorded coordinates" }

            val provider = PositionProvider(
                scan = { WifiScan.Success(observations) },
                loadDataset = loadDataset,
            )
            return PositionTraceReplay(
                signalCount = observations.size,
                recordedX = recordedX,
                recordedZ = recordedZ,
                recordedAtUtc = cell(resultRow, "started_at_utc"),
                provider = provider,
            )
        }
    }
}
