package com.example.sensorcatalog.capture

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.ScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.example.sensorcatalog.data.WifiScanRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class WifiScanCapture(
    val records: List<WifiScanRecord>,
    val scanResults: List<ScanResult>,
    val overallStatus: String,
    val reason: String? = null,
)

class WifiScanCollector(private val context: Context) {
    @Suppress("DEPRECATION")
    suspend fun capture(): WifiScanCapture {
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            ?: return unavailable("UNSUPPORTED", "WifiManager is unavailable")
        val preflight = DiagnosticStatusRules.wifiScan(
            locationPermission = hasPermission(Manifest.permission.ACCESS_FINE_LOCATION),
            wifiStatePermission = hasPermission(Manifest.permission.ACCESS_WIFI_STATE),
            locationEnabled = locationManager?.isLocationEnabled == true,
            wifiEnabled = wifi.isWifiEnabled,
        )
        if (preflight.code != "READY") return unavailable(preflight.code, preflight.reason.orEmpty())

        val refreshStatus = try {
            requestScan(wifi)
        } catch (error: SecurityException) {
            "PERMISSION_DENIED" to (error.message ?: "Wi-Fi scan permission denied")
        } catch (error: RuntimeException) {
            "READ_ERROR" to (error.message ?: "Wi-Fi scan request failed")
        }

        val results = try {
            wifi.scanResults.orEmpty()
        } catch (error: SecurityException) {
            return unavailable("PERMISSION_DENIED", error.message ?: "Cannot read Wi-Fi scan results")
        } catch (error: RuntimeException) {
            return unavailable("READ_ERROR", error.message ?: "Cannot read Wi-Fi scan results")
        }

        if (results.isEmpty()) {
            val (status, reason) = refreshStatus
            val emptyStatus = DiagnosticStatusRules.emptyWifiScanResults(status)
            return unavailable(emptyStatus.code, reason ?: emptyStatus.reason.orEmpty())
        }

        val nowUs = SystemClock.elapsedRealtimeNanos() / 1_000L
        val records = results.map { result ->
            val ageMs = ((nowUs - result.timestamp).coerceAtLeast(0L)) / 1_000L
            val freshness = DiagnosticStatusRules.scanFreshness(ageMs, STALE_AFTER_MS)
            WifiScanRecord(
                status = freshness.code,
                reason = freshness.reason,
                scanTimestampElapsedUs = result.timestamp,
                ageMs = ageMs,
                ssid = result.SSID,
                bssid = result.BSSID,
                rssiDbm = result.level,
                frequencyMhz = result.frequency,
                channelWidth = result.channelWidth,
                capabilities = result.capabilities,
                responder80211mc = result.is80211mcResponder,
                responder80211az = if (Build.VERSION.SDK_INT >= 35) result.is80211azNtbResponder else null,
            )
        }
        return WifiScanCapture(records, results, refreshStatus.first, refreshStatus.second)
    }

    private suspend fun requestScan(wifi: WifiManager): Pair<String, String?> {
        if (!hasPermission(Manifest.permission.CHANGE_WIFI_STATE)) {
            return "PERMISSION_DENIED" to "CHANGE_WIFI_STATE permission is not granted"
        }

        val registration = withContext(Dispatchers.Main.immediate) {
            val receiver = ScanReceiver()
            val filter = IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
            if (Build.VERSION.SDK_INT >= 33) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                context.registerReceiver(receiver, filter)
            }
            receiver
        }
        return try {
            @Suppress("DEPRECATION")
            val requested = wifi.startScan()
            if (!requested) return "SCAN_NOT_STARTED" to "The platform rejected or throttled the scan request"
            val updated = withContext(Dispatchers.Main.immediate) {
                withTimeoutOrNull(SCAN_TIMEOUT_MS) { registration.awaitResult() }
            }
            when (updated) {
                true -> "OK" to null
                false -> "STALE_RESULTS" to "The platform completed a scan without updating its result cache"
                null -> "TIMEOUT" to "Timed out waiting for Wi-Fi scan results"
            }
        } finally {
            withContext(Dispatchers.Main.immediate) {
                runCatching { context.unregisterReceiver(registration) }
            }
        }
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    private fun unavailable(status: String, reason: String) = WifiScanCapture(
        records = listOf(WifiScanRecord(status = status, reason = reason)),
        scanResults = emptyList(),
        overallStatus = status,
        reason = reason,
    )

    private class ScanReceiver : BroadcastReceiver() {
        private var continuation: kotlin.coroutines.Continuation<Boolean>? = null
        private var completedResult: Boolean? = null

        override fun onReceive(context: Context, intent: Intent) {
            val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
            completedResult = updated
            continuation?.resume(updated)
            continuation = null
        }

        suspend fun awaitResult(): Boolean {
            completedResult?.let { return it }
            return suspendCancellableCoroutine { cont ->
                completedResult?.let {
                    cont.resume(it)
                } ?: run {
                    continuation = cont
                    cont.invokeOnCancellation { if (continuation === cont) continuation = null }
                }
            }
        }
    }

    companion object {
        private const val SCAN_TIMEOUT_MS = 8_000L
        private const val STALE_AFTER_MS = 30_000L
    }
}
