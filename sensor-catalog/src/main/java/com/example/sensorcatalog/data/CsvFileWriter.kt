package com.example.sensorcatalog.data

import java.io.File
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object CsvFileWriter {
    fun write(file: File, header: List<String>, rows: Iterable<List<String?>>) {
        require(header.isNotEmpty()) { "CSV header must not be empty" }
        file.parentFile?.mkdirs()
        val temporary = File(file.parentFile, "${file.name}.tmp")
        try {
            OutputStreamWriter(temporary.outputStream(), StandardCharsets.UTF_8).buffered().use { writer ->
                writer.appendLine(header.joinToString(",") { encode(it) })
                rows.forEach { row ->
                    require(row.size == header.size) {
                        "CSV row has ${row.size} values but header has ${header.size} columns"
                    }
                    writer.appendLine(row.joinToString(",") { encode(it.orEmpty()) })
                }
            }
            try {
                Files.move(
                    temporary.toPath(), file.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            if (temporary.exists()) temporary.delete()
        }
    }

    fun encode(value: String): String {
        if (value.any { it == ',' || it == '"' || it == '\r' || it == '\n' }) {
            return "\"${value.replace("\"", "\"\"")}\""
        }
        return value
    }
}
