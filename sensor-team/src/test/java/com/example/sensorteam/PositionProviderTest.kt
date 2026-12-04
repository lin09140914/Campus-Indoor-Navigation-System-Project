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

class PositionProviderTest {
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
