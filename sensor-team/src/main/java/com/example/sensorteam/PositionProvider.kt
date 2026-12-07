package com.example.sensorteam

import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

data class SvgPosition(val u: Double, val v: Double)

internal data class PositionOptions(
    val buildingId: String = "eng5",
    val mapVersion: String = "1.1",
    val coordinateSystemId: String = "1.1",
)

@Serializable
internal data class LocalizationPosition(val x: Double, val z: Double, val floor: Int)

@Serializable
internal data class LocalizationResult(
    @SerialName("building_id") val buildingId: String,
    @SerialName("map_version") val mapVersion: String,
    @SerialName("coordinate_system_id") val coordinateSystemId: String,
    val position: LocalizationPosition,
    val confidence: Double,
    val timestamp: String,
)

internal enum class PositionError {
    PERMISSION, WIFI_DISABLED, LOCATION_DISABLED, SCAN_REJECTED, SCAN_TIMEOUT,
    SCAN_UNAVAILABLE, DATASET, INSUFFICIENT_SIGNALS,
}

internal sealed interface PositionResult {
    val trace: File?
    data class Success(val localization: LocalizationResult, override val trace: File? = null) : PositionResult
    data class Failure(val reason: PositionError, override val trace: File? = null) : PositionResult
}

internal sealed interface WifiScan {
    data class Success(val observations: List<WifiObservation>) : WifiScan
    data class Failure(val reason: PositionError) : WifiScan
}

internal class PositionProvider(
    private val scan: suspend () -> WifiScan,
    private val traceDirectory: File? = null,
    private val reportWriteError: (Exception) -> Unit = {},
    loadFingerprints: () -> List<Fingerprint>,
) {
    private val matcher by lazy {
        try {
            FingerprintMatcher(loadFingerprints())
        } catch (_: IOException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    suspend fun getCurrentPosition(options: PositionOptions = PositionOptions()): PositionResult {
        val trace = PositionTrace(UUID.randomUUID().toString(), Instant.now())
        val result = locate(trace, options)
        val directory = traceDirectory ?: return result
        val file = withContext(Dispatchers.IO) {
            try {
                trace.save(directory, result)
            } catch (error: IOException) {
                reportWriteError(error)
                null
            } catch (error: SecurityException) {
                reportWriteError(error)
                null
            }
        }
        return when (result) {
            is PositionResult.Success -> result.copy(trace = file)
            is PositionResult.Failure -> result.copy(trace = file)
        }
    }

    private suspend fun locate(trace: PositionTrace, options: PositionOptions): PositionResult {
        val readyMatcher = withContext(Dispatchers.IO) { matcher?.takeIf { it.hasEnoughReferences } }
            ?: return PositionResult.Failure(PositionError.DATASET)

        return when (val result = scan()) {
            is WifiScan.Failure -> PositionResult.Failure(result.reason)
            is WifiScan.Success -> withContext(Dispatchers.Default) {
                trace.raw = result.observations
                val estimate = readyMatcher.estimate(result.observations) { trace.match = it }
                    ?: return@withContext PositionResult.Failure(PositionError.INSUFFICIENT_SIGNALS)
                PositionResult.Success(
                    LocalizationResult(
                        buildingId = options.buildingId,
                        mapVersion = options.mapVersion,
                        coordinateSystemId = options.coordinateSystemId,
                        position = LocalizationPosition(x = estimate.u, z = estimate.v, floor = 1),
                        confidence = 0.0,
                        timestamp = Instant.now().toString(),
                    ),
                )
            }
        }
    }
}
