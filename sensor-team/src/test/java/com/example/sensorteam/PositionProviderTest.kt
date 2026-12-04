package com.example.sensorteam

import java.io.File
import java.io.IOException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class PositionProviderTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test
    fun writesExactMatchDiagnosticsAndSeparateCsvFiles() = runBlocking {
        val directory = temporary.newFolder()
        val special = WifiObservation("a,\"b", -85)
        val observations = scan + scan.first() + special
        val provider = PositionProvider({ WifiScan.Success(observations) }, directory) { references }
        val first = provider.getCurrentPosition() as PositionResult.Success
        val second = provider.getCurrentPosition() as PositionResult.Success
        assertNotEquals(first.trace, second.trace)
        assertEquals(2, directory.listFiles()!!.size)
        val rows = first.trace!!.readLines()
        val header = rows.first().split(',')
        fun row(type: String) = rows.drop(1).map { it.split(',') }.filter { it[2] == type }
        fun value(row: List<String>, column: String) = row[header.indexOf(column)]
        assertEquals(scan.size + 2, row("raw").size)
        assertEquals(2, row("raw").count { value(it, "bssid") == scan.first().bssid })
        assertTrue(rows.any { it.contains("\"a,\"\"b\"") })
        assertEquals(standardize(observations), row("normalized").associate {
            value(it, "bssid") to value(it, "z_score").toDouble()
        })
        assertEquals(listOf("0.0", "0.0", "0.0"), row("neighbor").map { value(it, "score") })
        assertEquals(listOf("10.0", "10.0", "10.0"), row("neighbor").map { value(it, "weight") })
        assertEquals(first.position.u, value(row("result").single(), "u").toDouble(), 0.0)
        assertEquals(first.position.v, value(row("result").single(), "v").toDouble(), 0.0)
    }

    @Test
    fun recordsFailureStageAndKeepsPositionResultOnStorageError() = runBlocking {
        val dir = temporary.newFolder()
        val zeroVariance = scan.map { it.copy(rssi = -70) }
        val cases = listOf(
            Triple(WifiScan.Failure(PositionError.SCAN_TIMEOUT), references, "scan,SCAN_TIMEOUT"),
            Triple(WifiScan.Success(scan), emptyList(), "dataset,DATASET"),
            Triple(WifiScan.Success(zeroVariance), references, "normalization,ZERO_VARIANCE"),
            Triple(WifiScan.Success(emptyList()), references, "normalization,NO_VALID_OBSERVATIONS"),
            Triple(WifiScan.Success(scan.take(3)), references, "matching,INSUFFICIENT_REFERENCE_OVERLAP"),
        )
        for ((wifi, data, expected) in cases) {
            val provider = PositionProvider({ wifi }, dir) { data }
            val result = provider.getCurrentPosition() as PositionResult.Failure
            val rows = result.trace!!.readLines()
            assertTrue(rows[1].contains(",failure,$expected,"))
            assertTrue(rows[1].endsWith(",,"))
            if (expected.startsWith("matching")) {
                assertEquals(3, rows.count { it.contains(",raw,") })
                assertEquals(3, rows.count { it.contains(",normalized,") })
            }
        }
        val unusableDirectory = temporary.newFile()
        var reported = false
        val provider = PositionProvider({ WifiScan.Success(scan) }, unusableDirectory, { reported = true }) {
            references
        }
        val expected = PositionProvider({ WifiScan.Success(scan) }) { references }.getCurrentPosition()
        assertEquals(expected, provider.getCurrentPosition())
        assertTrue(reported)
    }
    private val scan = listOf(-60, -70, -80, -90).mapIndexed { index, rssi ->
        WifiObservation("aa:00:00:00:00:0$index", rssi)
    }
    private val references = listOf(10.0, 20.0, 30.0).map { u ->
        Fingerprint(SvgPosition(u, 2 * u), scan)
    }

    @Test
    fun standardizesAcrossAllAccessPointsAndRemovesUniformOffsets() {
        val standardized = standardize(scan)
        assertEquals(standardized, standardize(scan.map { it.copy(rssi = it.rssi - 5) }))
        assertNotEquals(
            standardized?.get(scan.first().bssid),
            standardize(scan + WifiObservation("bb:00:00:00:00:00", -100))?.get(scan.first().bssid),
        )
        assertEquals(standardized, standardize(scan + WifiObservation("AA:00:00:00:00:00", -95)))
        assertNull(standardize(scan.map { it.copy(rssi = -70) }))
    }

    @Test
    fun givesMoreWeightToTheBetterMatch() {
        val reversed = scan.zip(scan.reversed()).map { (original, other) ->
            original.copy(rssi = other.rssi)
        }
        val matches = references.take(1) + references.drop(1).map { it.copy(observations = reversed) }
        val result = FingerprintMatcher(matches).estimate(scan)!!
        assertEquals(11.304347826, result.u, 1e-8)
        assertEquals(2 * result.u, result.v, 1e-8)
    }

    @Test
    fun returnsExplicitResultsAndLoadsReferencesOnce() = runBlocking {
        var loads = 0
        var request = 0
        val provider = PositionProvider(
            scan = {
                when (request++) {
                    0 -> WifiScan.Success(scan)
                    1 -> WifiScan.Success(scan.take(3))
                    else -> WifiScan.Failure(PositionError.SCAN_TIMEOUT)
                }
            },
            loadFingerprints = { loads++; references },
        )
        val result = provider.getCurrentPosition() as PositionResult.Success
        assertEquals(20.0, result.position.u, 1e-8)
        assertEquals(40.0, result.position.v, 1e-8)
        assertEquals(PositionResult.Failure(PositionError.INSUFFICIENT_SIGNALS), provider.getCurrentPosition())
        assertEquals(PositionResult.Failure(PositionError.SCAN_TIMEOUT), provider.getCurrentPosition())
        assertEquals(1, loads)
    }

    @Test
    fun rejectsMissingDatasetBeforeScanning() = runBlocking {
        val provider = PositionProvider({ error("Unexpected scan") }) { throw IOException() }
        assertEquals(PositionResult.Failure(PositionError.DATASET), provider.getCurrentPosition())
    }

    @Test
    fun loadsPackagedSourceRecordsWhenAvailable() {
        val source = File("../sensor-data/wifi-fingerprint/raw", FINGERPRINT_ASSET)
        assumeTrue(source.isFile)
        val fingerprints = parseFingerprints(source.readText())
        assertTrue(fingerprints.size >= 3)
        assertTrue(fingerprints.groupingBy { it.position }.eachCount().values.any { it > 1 })
        assertTrue(FingerprintMatcher(fingerprints).hasEnoughReferences)
    }
}
