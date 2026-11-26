package com.example.sensorcatalog.capture

import android.hardware.Sensor
import android.hardware.SensorDirectChannel
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.example.sensorcatalog.data.SensorInventoryRecord
import com.example.sensorcatalog.data.SensorSampleRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

data class SensorCapture(
    val inventory: List<SensorInventoryRecord>,
    val samples: List<SensorSampleRecord>,
)

class SensorCollector(private val sensorManager: SensorManager) {
    suspend fun capture(durationMs: Long = DEFAULT_DURATION_MS): SensorCapture {
        val sensors = try {
            sensorManager.getSensorList(Sensor.TYPE_ALL)
        } catch (error: RuntimeException) {
            return SensorCapture(
                inventory = listOf(SensorInventoryRecord("READ_ERROR", error.message ?: "sensor enumeration failed")),
                samples = listOf(SensorSampleRecord("READ_ERROR", error.message ?: "sensor enumeration failed")),
            )
        }

        val inventory = sensors.map(::toInventoryRecord)
        if (sensors.isEmpty()) {
            return SensorCapture(
                inventory = listOf(SensorInventoryRecord("NO_SENSORS", "SensorManager returned no sensors")),
                samples = listOf(SensorSampleRecord("NO_SENSORS", "SensorManager returned no sensors")),
            )
        }

        val readings = java.util.Collections.synchronizedList(mutableListOf<SensorSampleRecord>())
        val received = ConcurrentHashMap.newKeySet<Int>()
        val unregistered = mutableListOf<SensorSampleRecord>()
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                received.add(event.sensor.id)
                readings += SensorSampleRecord(
                    status = "OK",
                    sensorId = event.sensor.id.toString(),
                    sensorType = event.sensor.type,
                    sensorName = event.sensor.name,
                    timestampElapsedNs = event.timestamp,
                    accuracy = event.accuracy,
                    valuesJson = event.values.joinToString(prefix = "[", postfix = "]") { value ->
                        if (value.isFinite()) value.toString() else "null"
                    },
                )
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }

        withContext(Dispatchers.Main.immediate) {
            sensors.forEach { sensor ->
                try {
                    val registered = sensorManager.registerListener(
                        listener,
                        sensor,
                        SensorManager.SENSOR_DELAY_NORMAL,
                    )
                    if (!registered) {
                        unregistered += unavailable(sensor, "REGISTER_FAILED", "SensorManager rejected listener registration")
                    }
                } catch (error: SecurityException) {
                    unregistered += unavailable(sensor, "PERMISSION_DENIED", error.message ?: "sensor permission denied")
                } catch (error: RuntimeException) {
                    unregistered += unavailable(sensor, "READ_ERROR", error.message ?: "sensor listener registration failed")
                }
            }
        }

        try {
            delay(durationMs.coerceAtLeast(1L))
        } finally {
            withContext(Dispatchers.Main.immediate) { sensorManager.unregisterListener(listener) }
        }

        val noSamples = sensors.asSequence()
            .filter { it.id !in received && unregistered.none { row -> row.sensorId == it.id.toString() } }
            .map { unavailable(it, "NO_SAMPLE", "No event was received during the capture window") }
            .toList()
        return SensorCapture(inventory, synchronized(readings) { readings.toList() } + unregistered + noSamples)
    }

    private fun toInventoryRecord(sensor: Sensor) = SensorInventoryRecord(
        status = "AVAILABLE",
        id = sensor.id.toString(),
        type = sensor.type,
        typeName = sensor.stringType,
        name = sensor.name,
        vendor = sensor.vendor,
        version = sensor.version,
        resolution = sensor.resolution,
        maximumRange = sensor.maximumRange,
        power = sensor.power,
        minimumDelayUs = sensor.minDelay,
        maximumDelayUs = sensor.maxDelay,
        fifoReservedEventCount = sensor.fifoReservedEventCount,
        fifoMaximumEventCount = sensor.fifoMaxEventCount,
        reportingMode = reportingMode(sensor.reportingMode),
        wakeUp = sensor.isWakeUpSensor,
        dynamic = sensor.isDynamicSensor,
        additionalInfoSupported = sensor.isAdditionalInfoSupported,
        highestDirectReportRateLevel = sensor.highestDirectReportRateLevel,
        directMemoryChannelSupported = sensor.isDirectChannelTypeSupported(SensorDirectChannel.TYPE_MEMORY_FILE),
        directHardwareBufferChannelSupported = sensor.isDirectChannelTypeSupported(SensorDirectChannel.TYPE_HARDWARE_BUFFER),
    )

    private fun reportingMode(mode: Int) = when (mode) {
        Sensor.REPORTING_MODE_CONTINUOUS -> "CONTINUOUS"
        Sensor.REPORTING_MODE_ON_CHANGE -> "ON_CHANGE"
        Sensor.REPORTING_MODE_ONE_SHOT -> "ONE_SHOT"
        Sensor.REPORTING_MODE_SPECIAL_TRIGGER -> "SPECIAL_TRIGGER"
        else -> "UNKNOWN"
    }

    private fun unavailable(sensor: Sensor, status: String, reason: String) = SensorSampleRecord(
        status = status,
        reason = reason,
        sensorId = sensor.id.toString(),
        sensorType = sensor.type,
        sensorName = sensor.name,
    )

    companion object {
        const val DEFAULT_DURATION_MS = 10_000L
    }
}
