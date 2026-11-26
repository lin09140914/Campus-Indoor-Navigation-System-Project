package com.example.sensorcatalog.data

import android.os.Environment
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.UUID

@RunWith(AndroidJUnit4::class)
class CsvCaptureStoreInstrumentedTest {
    @Test
    fun createsAllCaptureFilesUnderApplicationSpecificDocumentsDirectory() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val base = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS) ?: context.filesDir
        val root = File(base, "sensor-catalog-instrumented-tests")
        val store = CsvCaptureStore(root) { UUID.randomUUID().toString() }
        val files = store.createRunFiles()

        try {
            store.write(
                files,
                listOf(SensorInventoryRecord("AVAILABLE", type = 1)),
                listOf(SensorSampleRecord("NO_SAMPLE", "No event")),
                listOf(WifiScanRecord("NO_RESULTS", "No AP")),
                listOf(WifiRttRecord("UNSUPPORTED", "Not supported")),
            )

            assertTrue(files.directory.absolutePath.startsWith(base.absolutePath))
            assertTrue(files.all.all { it.isFile && it.length() > 0 })
        } finally {
            root.deleteRecursively()
        }
    }
}
