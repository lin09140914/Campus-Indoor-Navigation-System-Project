package com.example.sensorcatalog.data

import com.example.sensorcatalog.capture.CaptureCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CaptureModelsTest {
    @Test
    fun sensorInventoryMapsEverySpecificationFieldInHeaderOrder() {
        val row = SensorInventoryRecord(
            status = "AVAILABLE",
            id = "7",
            type = 1,
            typeName = "android.sensor.accelerometer",
            name = "Accelerometer",
            vendor = "Example",
            version = 2,
            resolution = 0.01f,
            maximumRange = 39.2f,
            power = 0.2f,
            minimumDelayUs = 10_000,
            maximumDelayUs = 1_000_000,
            reportingMode = "CONTINUOUS",
            wakeUp = false,
            dynamic = false,
        ).toCsvRow()

        assertEquals(CaptureCoordinator.INVENTORY_HEADER.size, row.size)
        assertEquals("AVAILABLE", row[0])
        assertEquals("7", row[2])
        assertEquals("android.sensor.accelerometer", row[4])
        assertEquals("CONTINUOUS", row[15])
        assertEquals("false", row[16])
    }

    @Test
    fun missingSensorInventoryUsesBlankFieldsAndExplicitReason() {
        val row = SensorInventoryRecord("READ_ERROR", "enumeration denied").toCsvRow()

        assertEquals(CaptureCoordinator.INVENTORY_HEADER.size, row.size)
        assertEquals("READ_ERROR", row[0])
        assertEquals("enumeration denied", row[1])
        assertNull(row[2])
    }

    @Test
    fun sampleRowPreservesTimestampAndRawValues() {
        val row = SensorSampleRecord(
            status = "OK",
            sensorId = "3",
            sensorType = 4,
            timestampElapsedNs = 123456789L,
            accuracy = 3,
            valuesJson = "[0.1,-0.2,9.8]",
        ).toCsvRow()

        assertEquals(CaptureCoordinator.SAMPLE_HEADER.size, row.size)
        assertEquals("123456789", row[5])
        assertEquals("[0.1,-0.2,9.8]", row[7])
    }

    @Test
    fun wifiFingerprintRowPreservesPopulatedAccessPointFields() {
        val row = WifiScanRecord(
            status = "OK",
            scanTimestampElapsedUs = 1_234_000L,
            ageMs = 42,
            ssid = "Campus, Guest",
            bssid = "00:11:22:33:44:55",
            rssiDbm = -58,
            frequencyMhz = 5180,
            capabilities = "[EHT,SAE]",
            responder80211mc = true,
        ).toCsvRow()

        assertEquals(CaptureCoordinator.WIFI_HEADER.size, row.size)
        assertEquals("Campus, Guest", row[4])
        assertEquals("-58", row[6])
        assertEquals("true", row[10])
    }
}
