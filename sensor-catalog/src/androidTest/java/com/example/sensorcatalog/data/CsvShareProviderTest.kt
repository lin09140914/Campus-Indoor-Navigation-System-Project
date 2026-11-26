package com.example.sensorcatalog.data

import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class CsvShareProviderTest {
    @Test
    fun generatedCaptureCsvCanBeOpenedThroughShareUri() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val root = context.getExternalFilesDir("Documents") ?: context.filesDir
        val directory = File(File(root, "sensor-catalog"), "provider-test")
        assertTrue(directory.mkdirs() || directory.isDirectory)
        val csv = File(directory, "sensor_inventory.csv").apply { writeText("status\nOK\n") }

        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", csv)
            val contents = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
            assertEquals("status\nOK\n", contents)
        } finally {
            directory.deleteRecursively()
        }
    }
}
