package com.example.sensorcatalog.data

data class SensorInventoryRecord(
    val status: String,
    val reason: String? = null,
    val id: String? = null,
    val type: Int? = null,
    val typeName: String? = null,
    val name: String? = null,
    val vendor: String? = null,
    val version: Int? = null,
    val resolution: Float? = null,
    val maximumRange: Float? = null,
    val power: Float? = null,
    val minimumDelayUs: Int? = null,
    val maximumDelayUs: Int? = null,
    val fifoReservedEventCount: Int? = null,
    val fifoMaximumEventCount: Int? = null,
    val reportingMode: String? = null,
    val wakeUp: Boolean? = null,
    val dynamic: Boolean? = null,
    val additionalInfoSupported: Boolean? = null,
    val highestDirectReportRateLevel: Int? = null,
    val directMemoryChannelSupported: Boolean? = null,
    val directHardwareBufferChannelSupported: Boolean? = null,
) {
    fun toCsvRow() = listOf(
        status, reason, id, type, typeName, name, vendor, version, resolution,
        maximumRange, power, minimumDelayUs, maximumDelayUs, fifoReservedEventCount,
        fifoMaximumEventCount, reportingMode, wakeUp, dynamic, additionalInfoSupported,
        highestDirectReportRateLevel, directMemoryChannelSupported, directHardwareBufferChannelSupported,
    ).map { it?.toString() }
}

data class SensorSampleRecord(
    val status: String,
    val reason: String? = null,
    val sensorId: String? = null,
    val sensorType: Int? = null,
    val sensorName: String? = null,
    val timestampElapsedNs: Long? = null,
    val accuracy: Int? = null,
    val valuesJson: String? = null,
) {
    fun toCsvRow() = listOf(
        status, reason, sensorId, sensorType, sensorName, timestampElapsedNs, accuracy, valuesJson,
    ).map { it?.toString() }
}

data class WifiScanRecord(
    val status: String,
    val reason: String? = null,
    val scanTimestampElapsedUs: Long? = null,
    val ageMs: Long? = null,
    val ssid: String? = null,
    val bssid: String? = null,
    val rssiDbm: Int? = null,
    val frequencyMhz: Int? = null,
    val channelWidth: Int? = null,
    val capabilities: String? = null,
    val responder80211mc: Boolean? = null,
    val responder80211az: Boolean? = null,
) {
    fun toCsvRow() = listOf(
        status, reason, scanTimestampElapsedUs, ageMs, ssid, bssid, rssiDbm, frequencyMhz,
        channelWidth, capabilities, responder80211mc, responder80211az,
    ).map { it?.toString() }
}

data class WifiRttRecord(
    val status: String,
    val reason: String? = null,
    val deviceSupported: Boolean? = null,
    val currentlyAvailable: Boolean? = null,
    val permissionGranted: Boolean? = null,
    val bssid: String? = null,
    val rangingStatus: Int? = null,
    val distanceMm: Int? = null,
    val standardDeviationMm: Int? = null,
    val rssiDbm: Int? = null,
    val rangingTimestampMs: Long? = null,
    val attemptedMeasurements: Int? = null,
    val successfulMeasurements: Int? = null,
) {
    fun toCsvRow() = listOf(
        status, reason, deviceSupported, currentlyAvailable, permissionGranted, bssid,
        rangingStatus, distanceMm, standardDeviationMm, rssiDbm, rangingTimestampMs,
        attemptedMeasurements, successfulMeasurements,
    ).map { it?.toString() }
}

data class CaptureFiles(
    val directory: java.io.File,
    val inventory: java.io.File,
    val samples: java.io.File,
    val wifiScan: java.io.File,
    val wifiRtt: java.io.File,
) {
    val all: List<java.io.File> get() = listOf(inventory, samples, wifiScan, wifiRtt)
}
