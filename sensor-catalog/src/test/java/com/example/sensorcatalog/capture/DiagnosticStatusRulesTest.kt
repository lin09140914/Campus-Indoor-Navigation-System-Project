package com.example.sensorcatalog.capture

import org.junit.Assert.assertEquals
import org.junit.Test

class DiagnosticStatusRulesTest {
    @Test
    fun wifiScanReportsPermissionAndSettingFailures() {
        assertEquals("PERMISSION_DENIED", DiagnosticStatusRules.wifiScan(false, true, true, true).code)
        assertEquals("SETTING_DISABLED", DiagnosticStatusRules.wifiScan(true, true, false, true).code)
        assertEquals("SETTING_DISABLED", DiagnosticStatusRules.wifiScan(true, true, true, false).code)
        assertEquals("READY", DiagnosticStatusRules.wifiScan(true, true, true, true).code)
    }

    @Test
    fun rttSeparatesPhoneSupportAvailabilityAndEnvironment() {
        assertEquals("UNSUPPORTED", DiagnosticStatusRules.wifiRtt(false, true, true, true, true, 1).code)
        assertEquals("PERMISSION_DENIED", DiagnosticStatusRules.wifiRtt(true, false, true, true, true, 1).code)
        assertEquals("SETTING_DISABLED", DiagnosticStatusRules.wifiRtt(true, true, false, true, true, 1).code)
        assertEquals("UNAVAILABLE", DiagnosticStatusRules.wifiRtt(true, true, true, true, false, 1).code)
        assertEquals("NO_COMPATIBLE_AP", DiagnosticStatusRules.wifiRtt(true, true, true, true, true, 0).code)
        assertEquals("READY", DiagnosticStatusRules.wifiRtt(true, true, true, true, true, 2).code)
    }

    @Test
    fun scanFreshnessMarksStaleResults() {
        assertEquals("OK", DiagnosticStatusRules.scanFreshness(30_000, 30_000).code)
        assertEquals("STALE_RESULTS", DiagnosticStatusRules.scanFreshness(30_001, 30_000).code)
        assertEquals("NO_RESULTS", DiagnosticStatusRules.emptyWifiScanResults("OK").code)
        assertEquals("SCAN_NOT_STARTED", DiagnosticStatusRules.emptyWifiScanResults("SCAN_NOT_STARTED").code)
    }

    @Test
    fun rangingFailuresRemainDistinctFromSuccessfulMeasurements() {
        assertEquals("RANGING_FAILED", DiagnosticStatusRules.rangingRequestFailure(3).code)
        assertEquals("OK", DiagnosticStatusRules.rangingMeasurement(true).code)
        assertEquals("MEASUREMENT_FAILED", DiagnosticStatusRules.rangingMeasurement(false).code)
    }
}
