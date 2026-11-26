package com.example.sensorcatalog.capture

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SensorCollectorTest {
    @Test
    fun inventoryMatchesSensorsReportedByAndroid() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val expectedCount = manager.getSensorList(Sensor.TYPE_ALL).size

        val capture = SensorCollector(manager).capture(durationMs = 300)

        if (expectedCount == 0) {
            assertEquals("NO_SENSORS", capture.inventory.single().status)
        } else {
            assertEquals(expectedCount, capture.inventory.count { it.status == "AVAILABLE" })
            assertTrue(capture.inventory.all { it.type != null && it.name != null })
        }
        assertTrue(capture.samples.isNotEmpty())
    }

    @Test
    fun samplingProducesEitherReadingsOrAnExplicitUnavailableStatus() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager

        val capture = SensorCollector(manager).capture(durationMs = 500)

        assertTrue(capture.samples.all { it.status == "OK" || it.status in UNAVAILABLE_STATUSES })
        assertTrue(capture.samples.all { it.status == "OK" || !it.reason.isNullOrBlank() })
    }

    companion object {
        private val UNAVAILABLE_STATUSES = setOf("NO_SAMPLE", "PERMISSION_DENIED", "REGISTER_FAILED", "READ_ERROR", "NO_SENSORS")
    }
}
