package com.example.fingerprintlocalization

import android.Manifest
import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

internal data class WifiScanDiagnostic(
    val bssid: String?,
    val rssi: Int,
    val frequencyMhz: Int,
    val timestampDeltaUs: Long,
)

internal class WifiFingerprintScanner(
    private val context: Context,
    private val captureDiagnostics: Boolean,
) {
    suspend fun capture(): WifiScan = withContext(Dispatchers.Main.immediate) {
        // Without fine location Android returns no scan results instead of throwing.
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return@withContext WifiScan.Failure(PositionError.PERMISSION)
        }
        try {
            scan()
        } catch (_: SecurityException) {
            WifiScan.Failure(PositionError.PERMISSION)
        } catch (_: IllegalStateException) {
            WifiScan.Failure(PositionError.SCAN_UNAVAILABLE)
        }
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun scan(): WifiScan {
        val wifi = context.getSystemService(WifiManager::class.java)
            ?: return WifiScan.Failure(PositionError.SCAN_UNAVAILABLE)
        val location = context.getSystemService(LocationManager::class.java)
        if (!wifi.isWifiEnabled) return WifiScan.Failure(PositionError.WIFI_DISABLED)
        if (location?.isLocationEnabled != true) return WifiScan.Failure(PositionError.LOCATION_DISABLED)

        val updated = CompletableDeferred<Boolean>()
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                updated.complete(intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false))
            }
        }
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
            ContextCompat.RECEIVER_EXPORTED,
        )
        try {
            val startedUs = SystemClock.elapsedRealtimeNanos() / 1_000
            if (!wifi.startScan()) return WifiScan.Failure(PositionError.SCAN_REJECTED)
            when (withTimeoutOrNull(8_000) { updated.await() }) {
                null -> return WifiScan.Failure(PositionError.SCAN_TIMEOUT)
                false -> return WifiScan.Failure(PositionError.SCAN_UNAVAILABLE)
                true -> Unit
            }
            val results = wifi.scanResults.orEmpty()
            val diagnostics = if (captureDiagnostics) results.map { result ->
                WifiScanDiagnostic(result.BSSID, result.level, result.frequency, result.timestamp - startedUs)
            } else emptyList()
            val observations = results.mapNotNull { result ->
                val bssid = result.BSSID
                if (result.timestamp >= startedUs && bssid != null) {
                    WifiObservation(bssid, result.level)
                } else {
                    null
                }
            }
            return if (observations.isEmpty()) WifiScan.Failure(PositionError.SCAN_UNAVAILABLE, diagnostics)
            else WifiScan.Success(observations, diagnostics)
        } finally {
            context.unregisterReceiver(receiver)
        }
    }
}
