package com.example.sensorteam

import java.io.File
import java.io.IOException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SvgPosition(val u: Double, val v: Double)

internal enum class PositionError {
    PERMISSION, WIFI_DISABLED, LOCATION_DISABLED, SCAN_REJECTED, SCAN_TIMEOUT,
    SCAN_UNAVAILABLE, DATASET, INSUFFICIENT_SIGNALS,
}

internal sealed interface PositionResult {
    val trace: File?
    data class Success(val position: SvgPosition, override val trace: File? = null) : PositionResult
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

    suspend fun getCurrentPosition(): PositionResult {
        val trace = PositionTrace(UUID.randomUUID().toString(), Instant.now())
        val result = locate(trace)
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

    private suspend fun locate(trace: PositionTrace): PositionResult {
        val readyMatcher = withContext(Dispatchers.IO) { matcher?.takeIf { it.hasEnoughReferences } }
            ?: return PositionResult.Failure(PositionError.DATASET)

        return when (val result = scan()) {
            is WifiScan.Failure -> PositionResult.Failure(result.reason)
            is WifiScan.Success -> withContext(Dispatchers.Default) {
                trace.raw = result.observations
                readyMatcher.estimate(result.observations) { trace.match = it }?.let { PositionResult.Success(it) }
                    ?: PositionResult.Failure(PositionError.INSUFFICIENT_SIGNALS)
            }
        }
    }
}
