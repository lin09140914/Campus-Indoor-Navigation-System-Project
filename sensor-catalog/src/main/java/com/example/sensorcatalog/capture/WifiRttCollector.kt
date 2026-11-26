package com.example.sensorcatalog.capture

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.net.wifi.rtt.RangingRequest
import android.net.wifi.rtt.RangingResult
import android.net.wifi.rtt.RangingResultCallback
import android.net.wifi.rtt.WifiRttManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.example.sensorcatalog.data.WifiRttRecord
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

class WifiRttCollector(private val context: Context) {
    suspend fun capture(scanResults: List<ScanResult>): List<WifiRttRecord> {
        val supported = context.packageManager.hasSystemFeature(PackageManager.FEATURE_WIFI_RTT)
        val hasFineLocation = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION)
        val hasNearbyPermission = Build.VERSION.SDK_INT < 33 || hasPermission(Manifest.permission.NEARBY_WIFI_DEVICES)
        val permissionsGranted = hasFineLocation && hasNearbyPermission &&
            hasPermission(Manifest.permission.ACCESS_WIFI_STATE) &&
            hasPermission(Manifest.permission.CHANGE_WIFI_STATE)
        val locationEnabled = (context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager)?.isLocationEnabled == true
        val wifiEnabled = (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)?.isWifiEnabled == true

        if (!supported) {
            return listOf(record("UNSUPPORTED", "Device does not advertise Wi-Fi RTT support", supported, false, permissionsGranted))
        }
        if (!permissionsGranted) {
            return listOf(record("PERMISSION_DENIED", "RTT requires Wi-Fi and location permissions", supported, null, false))
        }

        val manager = context.getSystemService(Context.WIFI_RTT_RANGING_SERVICE) as? WifiRttManager
            ?: return listOf(record("UNSUPPORTED", "WifiRttManager is unavailable", supported, false, true))
        val available = try {
            manager.isAvailable
        } catch (error: SecurityException) {
            return listOf(record("PERMISSION_DENIED", error.message ?: "RTT permission denied", supported, null, false))
        } catch (error: RuntimeException) {
            return listOf(record("READ_ERROR", error.message ?: "Unable to check RTT availability", supported, null, true))
        }
        val preflight = DiagnosticStatusRules.wifiRtt(
            deviceSupported = supported,
            permissionsGranted = permissionsGranted,
            locationEnabled = locationEnabled,
            wifiEnabled = wifiEnabled,
            currentlyAvailable = available,
            compatibleResponderCount = 1,
        )
        if (preflight.code != "READY") {
            return listOf(record(preflight.code, preflight.reason, supported, available, permissionsGranted))
        }

        val responders = scanResults.filter { result ->
            result.is80211mcResponder || (Build.VERSION.SDK_INT >= 35 && result.is80211azNtbResponder)
        }.take(MAX_RESPONDERS)
        if (responders.isEmpty()) {
            val status = DiagnosticStatusRules.wifiRtt(supported, permissionsGranted, locationEnabled, wifiEnabled, available, 0)
            return listOf(record(status.code, status.reason, supported, available, permissionsGranted))
        }

        val request = try {
            RangingRequest.Builder().apply { responders.forEach(::addAccessPoint) }.build()
        } catch (error: RuntimeException) {
            return listOf(record("READ_ERROR", error.message ?: "Unable to create RTT request", supported, true, true))
        }

        val outcome = try {
            withTimeoutOrNull(RANGING_TIMEOUT_MS) {
                suspendCancellableCoroutine<RangingOutcome> { continuation ->
                    try {
                        manager.startRanging(request, context.mainExecutor, object : RangingResultCallback() {
                            override fun onRangingFailure(code: Int) {
                                if (continuation.isActive) continuation.resume(RangingOutcome.Failure(code))
                            }

                            override fun onRangingResults(results: List<RangingResult>) {
                                if (continuation.isActive) continuation.resume(RangingOutcome.Results(results))
                            }
                        })
                    } catch (error: SecurityException) {
                        if (continuation.isActive) continuation.resume(RangingOutcome.Error("PERMISSION_DENIED", error.message))
                    } catch (error: RuntimeException) {
                        if (continuation.isActive) continuation.resume(RangingOutcome.Error("READ_ERROR", error.message))
                    }
                }
            }
        } catch (error: RuntimeException) {
            return listOf(record("READ_ERROR", error.message ?: "RTT request failed", supported, true, true))
        }

        return when (outcome) {
            null -> listOf(record("TIMEOUT", "Timed out waiting for RTT measurements", supported, true, true))
            is RangingOutcome.Failure -> DiagnosticStatusRules.rangingRequestFailure(outcome.code).let { status ->
                listOf(record(status.code, status.reason, supported, true, true, outcome.code))
            }
            is RangingOutcome.Error -> listOf(record(outcome.status, outcome.message, supported, true, true))
            is RangingOutcome.Results -> outcome.results.map { result ->
                val measurementStatus = DiagnosticStatusRules.rangingMeasurement(result.status == RangingResult.STATUS_SUCCESS)
                if (measurementStatus.code == "OK") {
                    WifiRttRecord(
                        status = "OK",
                        deviceSupported = supported,
                        currentlyAvailable = true,
                        permissionGranted = true,
                        bssid = result.macAddress?.toString(),
                        rangingStatus = result.status,
                        distanceMm = result.distanceMm,
                        standardDeviationMm = result.distanceStdDevMm,
                        rssiDbm = result.rssi,
                        rangingTimestampMs = result.rangingTimestampMillis,
                        attemptedMeasurements = result.numAttemptedMeasurements,
                        successfulMeasurements = result.numSuccessfulMeasurements,
                    )
                } else {
                    WifiRttRecord(
                        status = measurementStatus.code,
                        reason = measurementStatus.reason,
                        deviceSupported = supported,
                        currentlyAvailable = true,
                        permissionGranted = true,
                        bssid = result.macAddress?.toString(),
                        rangingStatus = result.status,
                    )
                }
            }.ifEmpty { listOf(record("NO_RESULTS", "RTT returned no measurements", supported, true, true)) }
        }
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun record(
        status: String,
        reason: String?,
        supported: Boolean?,
        available: Boolean?,
        permissionGranted: Boolean?,
        rangingStatus: Int? = null,
    ) = WifiRttRecord(
        status = status,
        reason = reason,
        deviceSupported = supported,
        currentlyAvailable = available,
        permissionGranted = permissionGranted,
        rangingStatus = rangingStatus,
    )

    private sealed interface RangingOutcome {
        data class Results(val results: List<RangingResult>) : RangingOutcome
        data class Failure(val code: Int) : RangingOutcome
        data class Error(val status: String, val message: String?) : RangingOutcome
    }

    companion object {
        private const val MAX_RESPONDERS = 10
        private const val RANGING_TIMEOUT_MS = 10_000L
    }
}
