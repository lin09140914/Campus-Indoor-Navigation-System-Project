package com.example.sensorcatalog.capture

data class DiagnosticStatus(val code: String, val reason: String? = null)

object DiagnosticStatusRules {
    fun wifiScan(
        locationPermission: Boolean,
        wifiStatePermission: Boolean,
        locationEnabled: Boolean,
        wifiEnabled: Boolean,
    ): DiagnosticStatus = when {
        !locationPermission || !wifiStatePermission -> DiagnosticStatus("PERMISSION_DENIED", "Wi-Fi scan permissions are not granted")
        !locationEnabled -> DiagnosticStatus("SETTING_DISABLED", "Location services are disabled")
        !wifiEnabled -> DiagnosticStatus("SETTING_DISABLED", "Wi-Fi is disabled")
        else -> DiagnosticStatus("READY")
    }

    fun wifiRtt(
        deviceSupported: Boolean,
        permissionsGranted: Boolean,
        locationEnabled: Boolean,
        wifiEnabled: Boolean,
        currentlyAvailable: Boolean,
        compatibleResponderCount: Int,
    ): DiagnosticStatus = when {
        !deviceSupported -> DiagnosticStatus("UNSUPPORTED", "Device does not advertise Wi-Fi RTT support")
        !permissionsGranted -> DiagnosticStatus("PERMISSION_DENIED", "RTT requires Wi-Fi and location permissions")
        !locationEnabled -> DiagnosticStatus("SETTING_DISABLED", "Location services are disabled")
        !wifiEnabled -> DiagnosticStatus("SETTING_DISABLED", "Wi-Fi is disabled")
        !currentlyAvailable -> DiagnosticStatus("UNAVAILABLE", "RTT is currently unavailable")
        compatibleResponderCount <= 0 -> DiagnosticStatus("NO_COMPATIBLE_AP", "No RTT-capable access point was found")
        else -> DiagnosticStatus("READY")
    }

    fun scanFreshness(ageMs: Long, staleAfterMs: Long): DiagnosticStatus =
        if (ageMs > staleAfterMs) DiagnosticStatus("STALE_RESULTS", "Android returned an old scan result")
        else DiagnosticStatus("OK")

    fun emptyWifiScanResults(refreshStatus: String): DiagnosticStatus = when (refreshStatus) {
        "PERMISSION_DENIED", "SETTING_DISABLED", "TIMEOUT", "READ_ERROR", "SCAN_NOT_STARTED" ->
            DiagnosticStatus(refreshStatus, "No Wi-Fi scan results were available")
        else -> DiagnosticStatus("NO_RESULTS", "No Wi-Fi access points were returned")
    }

    fun rangingRequestFailure(code: Int) =
        DiagnosticStatus("RANGING_FAILED", "Ranging request failed with code $code")

    fun rangingMeasurement(success: Boolean) = if (success) DiagnosticStatus("OK")
    else DiagnosticStatus("MEASUREMENT_FAILED", "RTT responder returned a failed measurement")
}
