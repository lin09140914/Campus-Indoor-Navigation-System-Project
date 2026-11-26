package com.example.sensorcatalog.data

import java.io.File
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

class CsvCaptureStore(
    private val outputRoot: File,
    private val runIdProvider: () -> String = { RUN_ID_FORMAT.format(Instant.now()) },
) {
    fun createRunFiles(): CaptureFiles {
        check(outputRoot.exists() || outputRoot.mkdirs()) { "Cannot create sensor-catalog output directory" }
        val runId = runIdProvider()
        var directory = File(outputRoot, runId)
        var suffix = 1
        while (directory.exists()) directory = File(outputRoot, "$runId-${suffix++}")
        check(directory.mkdirs()) { "Cannot create capture output directory" }
        return CaptureFiles(
            directory = directory,
            inventory = File(directory, "sensor_inventory.csv"),
            samples = File(directory, "sensor_samples.csv"),
            wifiScan = File(directory, "wifi_scan.csv"),
            wifiRtt = File(directory, "wifi_rtt.csv"),
        )
    }

    fun write(
        files: CaptureFiles,
        inventory: List<SensorInventoryRecord>,
        samples: List<SensorSampleRecord>,
        wifiScan: List<WifiScanRecord>,
        wifiRtt: List<WifiRttRecord>,
    ) {
        require(files.directory.parentFile == outputRoot) { "Capture directory is outside sensor-catalog output root" }
        try {
            CsvFileWriter.write(files.inventory, INVENTORY_HEADER, inventory.map { it.toCsvRow() })
            CsvFileWriter.write(files.samples, SAMPLE_HEADER, samples.map { it.toCsvRow() })
            CsvFileWriter.write(files.wifiScan, WIFI_HEADER, wifiScan.map { it.toCsvRow() })
            CsvFileWriter.write(files.wifiRtt, RTT_HEADER, wifiRtt.map { it.toCsvRow() })
        } catch (error: Exception) {
            files.directory.deleteRecursively()
            throw error
        }
    }

    companion object {
        private val RUN_ID_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssSSS'Z'").withZone(ZoneOffset.UTC)

        val INVENTORY_HEADER = listOf(
            "status", "reason", "sensor_id", "type", "type_name", "name", "vendor", "version",
            "resolution", "maximum_range", "power_ma", "minimum_delay_us", "maximum_delay_us",
            "fifo_reserved_event_count", "fifo_maximum_event_count", "reporting_mode", "wake_up", "dynamic",
            "additional_info_supported", "highest_direct_report_rate_level", "direct_memory_channel_supported",
            "direct_hardware_buffer_channel_supported",
        )
        val SAMPLE_HEADER = listOf(
            "status", "reason", "sensor_id", "sensor_type", "sensor_name", "timestamp_elapsed_ns",
            "accuracy", "values_json",
        )
        val WIFI_HEADER = listOf(
            "status", "reason", "scan_timestamp_elapsed_us", "age_ms", "ssid", "bssid", "rssi_dbm",
            "frequency_mhz", "channel_width", "capabilities", "responder_80211mc", "responder_80211az",
        )
        val RTT_HEADER = listOf(
            "status", "reason", "device_supported", "currently_available", "permission_granted", "bssid",
            "ranging_status", "distance_mm", "standard_deviation_mm", "rssi_dbm", "ranging_timestamp_ms",
            "attempted_measurements", "successful_measurements",
        )
    }
}
