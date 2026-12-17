package com.example.fingerprintlocalization

import android.Manifest
import android.content.Context
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class SvgPosition(val u: Double, val v: Double)

enum class PositionError {
    PERMISSION, WIFI_DISABLED, LOCATION_DISABLED, SCAN_REJECTED, SCAN_TIMEOUT,
    SCAN_UNAVAILABLE, DATASET, INSUFFICIENT_SIGNALS,
}

/**
 * Outcome of [PositionProvider.getCurrentPosition]. A failure never carries coordinates
 * or a confidence. [trace] is the CSV diagnostic file, when the provider was created
 * with a trace directory and the file could be written.
 */
sealed interface PositionResult {
    val trace: File?
    data class Success(val position: Position, override val trace: File? = null) : PositionResult
    data class Failure(val reason: PositionError, override val trace: File? = null) : PositionResult
}

internal sealed interface WifiScan {
    val diagnostics: List<WifiScanDiagnostic>

    data class Success(
        val observations: List<WifiObservation>,
        override val diagnostics: List<WifiScanDiagnostic> = emptyList(),
    ) : WifiScan

    data class Failure(
        val reason: PositionError,
        override val diagnostics: List<WifiScanDiagnostic> = emptyList(),
    ) : WifiScan
}

/**
 * Wi-Fi fingerprint localization for eng5 1F.
 *
 * Create one with [create] and keep it for the screen or ViewModel: the fingerprint
 * dataset is loaded once, on the first call. The caller must hold
 * [REQUIRED_PERMISSIONS] before calling [getCurrentPosition]; otherwise the result is
 * `Failure(PERMISSION)`.
 *
 * Confidence is `1 / (1 + s)`, where `s` is the weighted mean KNN match score of the
 * neighbors that produced the position. A perfect match gives 1.0. The mapping is
 * provisional until the accuracy tests validate it; it does not change the position.
 */
class PositionProvider internal constructor(
    private val scan: suspend () -> WifiScan,
    private val traceDirectory: File? = null,
    private val reportWriteError: (Exception) -> Unit = {},
    private val now: () -> Instant = Instant::now,
    private val saveScanDiagnostics: Boolean = true,
    private val outputMapVersion: String = Floor1Map.MAP_VERSION,
    loadDataset: () -> FingerprintDataset,
) {
    private val matcher by lazy {
        try {
            FingerprintMatcher(loadDataset())
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun getCurrentPosition(): PositionResult {
        val trace = PositionTrace(UUID.randomUUID().toString(), Instant.now())
        val result = locate(trace)
        val directory = traceDirectory ?: return result
        val file = withContext(Dispatchers.IO) {
            val positionFile = saveTrace { trace.save(directory, result) }
            if (saveScanDiagnostics) saveTrace { trace.saveScanDiagnostics(directory) }
            positionFile
        }
        return when (result) {
            is PositionResult.Success -> result.copy(trace = file)
            is PositionResult.Failure -> result.copy(trace = file)
        }
    }

    private fun saveTrace(save: () -> File): File? = try {
        save()
    } catch (error: IOException) {
        reportWriteError(error)
        null
    } catch (error: SecurityException) {
        reportWriteError(error)
        null
    }

    private suspend fun locate(trace: PositionTrace): PositionResult {
        val readyMatcher = withContext(Dispatchers.IO) { matcher?.takeIf { it.hasEnoughReferences } }
            ?: return PositionResult.Failure(PositionError.DATASET)

        val result = scan()
        trace.scanDiagnostics = result.diagnostics
        return when (result) {
            is WifiScan.Failure -> PositionResult.Failure(result.reason)
            is WifiScan.Success -> withContext(Dispatchers.Default) {
                val scannedAt = now()
                trace.recordRaw(result.observations, readyMatcher::isAllowed)
                readyMatcher.estimate(result.observations) { trace.match = it }
                    ?.let { PositionResult.Success(toPosition(it, trace.match?.neighbors.orEmpty(), scannedAt)) }
                    ?: PositionResult.Failure(PositionError.INSUFFICIENT_SIGNALS)
            }
        }
    }

    private fun toPosition(svg: SvgPosition, neighbors: List<FingerprintNeighbor>, scannedAt: Instant) =
        Position(
            buildingId = Floor1Map.BUILDING_ID,
            mapVersion = outputMapVersion,
            coordinateSystemId = Floor1Map.COORDINATE_SYSTEM_ID,
            // eng5_LOCAL_PENDING: origin at the 1F viewBox top-left, +x = SVG right, +z = SVG down.
            position = Position.Coordinates(svg.u, svg.v, Floor1Map.FLOOR),
            confidence = confidence(neighbors),
            timestamp = scannedAt.truncatedTo(ChronoUnit.MILLIS).toString(),
            unit = Floor1Map.UNIT,
        )

    companion object {
        /** Source map accepted by the app after its 1F coordinate compatibility check. */
        const val NAVIGATION_SOURCE_MAP_VERSION = "2026-12-11-eng5-site-confirmation-draft1"

        /** Runtime permissions to request before calling [getCurrentPosition]. */
        @JvmField
        val REQUIRED_PERMISSIONS = arrayOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )

        /**
         * Creates a provider that scans with the device's Wi-Fi and matches against the
         * fingerprint dataset packaged in this library's assets.
         *
         * @param traceDirectory where to write the positioning and scan CSV files, or null for none.
         * @param onTraceWriteError called when a CSV cannot be written; the result is unaffected.
         * @param outputMapVersion version of the checked navigation graph that receives the result.
         */
        @JvmStatic
        @JvmOverloads
        fun create(
            context: Context,
            traceDirectory: File? = null,
            onTraceWriteError: (Exception) -> Unit = {},
            outputMapVersion: String = Floor1Map.MAP_VERSION,
        ): PositionProvider {
            require(outputMapVersion.isNotBlank())
            val appContext = context.applicationContext
            val scanner = WifiFingerprintScanner(appContext, captureDiagnostics = traceDirectory != null)
            return PositionProvider(scanner::capture, traceDirectory, onTraceWriteError,
                outputMapVersion = outputMapVersion) {
                loadFingerprintDataset(appContext.assets)
            }
        }
    }
}

internal fun confidence(neighbors: List<FingerprintNeighbor>): Double {
    val totalWeight = neighbors.sumOf { it.weight }
    if (neighbors.isEmpty() || totalWeight <= 0.0) return 0.0
    val meanScore = neighbors.sumOf { it.score * it.weight } / totalWeight
    return (1.0 / (1.0 + meanScore)).coerceIn(0.0, 1.0)
}
