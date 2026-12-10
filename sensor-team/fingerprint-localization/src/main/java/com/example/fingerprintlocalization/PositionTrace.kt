package com.example.fingerprintlocalization

import java.io.BufferedWriter
import java.io.File
import java.io.IOException
import java.time.Instant

internal class PositionTrace(private val id: String, private val startedAt: Instant) {
    private data class RawObservation(val observation: WifiObservation, val allowed: Boolean)

    private var raw: List<RawObservation>? = null
    var match: MatchDiagnostics? = null
    var scanDiagnostics: List<WifiScanDiagnostic> = emptyList()

    fun recordRaw(observations: List<WifiObservation>, isAllowed: (WifiObservation) -> Boolean) {
        raw = observations.map { RawObservation(it, isAllowed(it)) }
    }

    fun saveScanDiagnostics(directory: File): File =
        saveCsv(File(directory, "wifi-scan-$id.csv")) { writer ->
            writer.appendLine("bssid,rssi_dbm,frequency_mhz,timestamp_delta_us")
            for ((bssid, rssi, frequency, timestampDelta) in scanDiagnostics) {
                writer.appendLine("${csvField(bssid)},$rssi,$frequency,$timestampDelta")
            }
        }

    fun save(directory: File, result: PositionResult): File =
        saveCsv(File(directory, "position-$id.csv")) { writer ->
            writer.appendLine("request_id,started_at_utc,row_type,${columns.joinToString(",")}")
            fun row(type: String, vararg values: Pair<String, Any?>) {
                val fields = values.toMap()
                writer.appendLine((listOf(id, startedAt, type) + columns.map { fields[it] })
                    .joinToString(",") { csvField(it) })
            }
            val position = (result as? PositionResult.Success)?.position
            val error = (result as? PositionResult.Failure)?.reason
            val stage = when (error) {
                null -> null
                PositionError.DATASET -> "dataset"
                PositionError.INSUFFICIENT_SIGNALS -> if (match?.normalized == null) "normalization" else "matching"
                else -> "scan"
            }
            row("result", "status" to if (position != null) "success" else "failure",
                "failure_stage" to stage, "failure_reason" to (match?.failure ?: error?.name),
                "raw_count" to raw?.size, "normalized_count" to match?.let { it.normalized?.size ?: 0 },
                "qualifying_count" to match?.qualifyingCount,
                "u" to position?.position?.x, "v" to position?.position?.z)
            raw?.forEach { (observation, allowed) ->
                row("raw", "bssid" to observation.bssid, "rssi_dbm" to observation.rssi,
                    "in_bssid_allowlist" to allowed)
            }
            match?.normalized?.forEach { (bssid, score) ->
                row("normalized", "bssid" to bssid, "z_score" to score)
            }
            match?.neighbors?.forEachIndexed { index, neighbor ->
                row("neighbor", "rank" to index + 1, "shared_bssids" to neighbor.overlap,
                    "score" to neighbor.score, "weight" to neighbor.weight.takeIf { position != null },
                    "u" to neighbor.position.u, "v" to neighbor.position.v)
            }
        }

    private fun saveCsv(target: File, write: (BufferedWriter) -> Unit): File {
        val directory = checkNotNull(target.parentFile)
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Could not create position trace directory")
        }
        val temporary = File.createTempFile("position-", ".tmp", directory)
        try {
            temporary.bufferedWriter(Charsets.UTF_8).use(write)
            if (!temporary.renameTo(target)) throw IOException("Could not publish position trace")
            return target
        } finally {
            temporary.delete()
        }
    }

    private fun csvField(value: Any?): String {
        val text = value?.toString().orEmpty()
        return if (text.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
            "\"${text.replace("\"", "\"\"")}\""
        } else {
            text
        }
    }

    private companion object {
        val columns = listOf(
            "status", "failure_stage", "failure_reason", "raw_count", "normalized_count",
            "qualifying_count", "bssid", "rssi_dbm", "z_score", "rank", "shared_bssids", "score", "weight", "u", "v",
            "in_bssid_allowlist",
        )
    }
}
