package com.example.sensorcatalog.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CsvCaptureStoreTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun writesFourFilesAndKeepsEarlierRuns() {
        val store = CsvCaptureStore(temporaryFolder.root, runIdProvider = { "run" })
        val first = store.createRunFiles()
        store.write(
            first,
            listOf(SensorInventoryRecord("AVAILABLE", type = 1)),
            listOf(SensorSampleRecord("NO_SAMPLE", "No event")),
            listOf(WifiScanRecord("NO_RESULTS", "No AP")),
            listOf(WifiRttRecord("UNSUPPORTED", "Not supported")),
        )

        val second = store.createRunFiles()
        store.write(second, emptyList(), emptyList(), emptyList(), emptyList())

        assertEquals("run", first.directory.name)
        assertEquals("run-1", second.directory.name)
        assertTrue(first.all.all { it.isFile })
        assertTrue(second.all.all { it.isFile })
        assertTrue(first.inventory.readText().contains("AVAILABLE"))
        assertTrue(first.samples.readText().contains("NO_SAMPLE"))
    }

    @Test
    fun failedWriteRemovesIncompleteRunDirectory() {
        val store = CsvCaptureStore(temporaryFolder.root, runIdProvider = { "broken" })
        val files = store.createRunFiles()
        assertTrue(files.samples.mkdir())

        runCatching {
            store.write(
                files,
                listOf(SensorInventoryRecord("AVAILABLE")),
                emptyList(),
                emptyList(),
                emptyList(),
            )
        }

        assertFalse(files.directory.exists())
    }
}
