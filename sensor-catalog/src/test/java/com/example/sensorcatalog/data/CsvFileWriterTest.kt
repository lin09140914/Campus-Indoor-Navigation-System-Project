package com.example.sensorcatalog.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CsvFileWriterTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun escapesCommasQuotesAndLineBreaks() {
        assertEquals("plain", CsvFileWriter.encode("plain"))
        assertEquals("\"one,two\"", CsvFileWriter.encode("one,two"))
        assertEquals("\"say \"\"hi\"\"\"", CsvFileWriter.encode("say \"hi\""))
        assertEquals("\"line1\nline2\"", CsvFileWriter.encode("line1\nline2"))
    }

    @Test
    fun rejectsRowsWithWrongColumnCount() {
        assertThrows(IllegalArgumentException::class.java) {
            CsvFileWriter.write(temporaryFolder.root.resolve("unused.csv"), listOf("a", "b"), listOf(listOf("one")))
        }
    }

    @Test
    fun writesUtf8HeaderAndBlankUnavailableCells() {
        val file = temporaryFolder.root.resolve("capture.csv")
        CsvFileWriter.write(file, listOf("status", "value"), listOf(listOf("NO_SAMPLE", null)))

        assertEquals("status,value\nNO_SAMPLE,\n", file.readText(Charsets.UTF_8))
        assertTrue(file.exists())
    }
}
