package com.example.sensorteam

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SvgPosition(val u: Double, val v: Double)

internal enum class PositionError {
    PERMISSION, WIFI_DISABLED, LOCATION_DISABLED, SCAN_REJECTED, SCAN_TIMEOUT,
    SCAN_UNAVAILABLE, DATASET, INSUFFICIENT_SIGNALS,
}

internal sealed interface PositionResult {
    data class Success(val position: SvgPosition) : PositionResult
    data class Failure(val reason: PositionError) : PositionResult
}

internal sealed interface WifiScan {
    data class Success(val observations: List<WifiObservation>) : WifiScan
    data class Failure(val reason: PositionError) : WifiScan
}

internal class PositionProvider(
    private val scan: suspend () -> WifiScan,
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
        val readyMatcher = withContext(Dispatchers.IO) { matcher?.takeIf { it.hasEnoughReferences } }
            ?: return PositionResult.Failure(PositionError.DATASET)

        return when (val result = scan()) {
            is WifiScan.Failure -> PositionResult.Failure(result.reason)
            is WifiScan.Success -> withContext(Dispatchers.Default) {
                readyMatcher.estimate(result.observations)?.let { PositionResult.Success(it) }
                    ?: PositionResult.Failure(PositionError.INSUFFICIENT_SIGNALS)
            }
        }
    }
}
