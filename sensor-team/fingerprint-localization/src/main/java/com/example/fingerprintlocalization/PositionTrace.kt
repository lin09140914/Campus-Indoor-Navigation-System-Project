package com.example.fingerprintlocalization

import java.io.File
import java.io.IOException
import java.time.Instant

internal class PositionTrace(private val id: String, private val startedAt: Instant) {
    var raw: List<WifiObservation>? = null
    var match: MatchDiagnostics? = null

    fun save(directory: File, result: PositionResult): File {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("Could not create position trace directory")
        }
        val target = File(directory, "position-$id.csv")
        val temporary = File.createTempFile("position-", ".tmp", directory)
        try {
            temporary.bufferedWriter(Charsets.UTF_8).use { writer ->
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
                raw?.forEach { row("raw", "bssid" to it.bssid, "rssi_dbm" to it.rssi) }
                match?.normalized?.forEach { (bssid, score) ->
                    row("normalized", "bssid" to bssid, "z_score" to score)
                }
                match?.neighbors?.forEachIndexed { index, neighbor ->
                    row("neighbor", "rank" to index + 1, "shared_bssids" to neighbor.overlap,
                        "score" to neighbor.score, "weight" to neighbor.weight.takeIf { position != null },
                        "u" to neighbor.position.u, "v" to neighbor.position.v)
                }
            }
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
        )
    }
}
