package com.example.fingerprintlocalization

import java.io.File
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
        val provider = PositionProvider({ WifiScan.Success(observations) }, directory) { dataset }
        val first = provider.getCurrentPosition() as PositionResult.Success
        val second = provider.getCurrentPosition() as PositionResult.Success
        assertNotEquals(first.trace, second.trace)
        assertEquals(4, directory.listFiles()!!.size)
        val rows = first.trace!!.readLines()
        val header = rows.first().split(',')
        fun row(type: String) = rows.drop(1).map { it.split(',') }.filter { it[2] == type }
        fun value(row: List<String>, column: String) = row[header.indexOf(column)]
        assertEquals(scan.size + 2, row("raw").size)
        assertEquals("in_bssid_allowlist", header.last())
        assertEquals(List(scan.size + 1) { "true" } + "false", row("raw").map { it.last() })
        assertEquals(observations.size.toString(), value(row("result").single(), "raw_count"))
        assertTrue(row("result").single().last().isEmpty())
        assertEquals(2, row("raw").count { value(it, "bssid") == scan.first().bssid })
        assertTrue(rows.any { it.contains("\"a,\"\"b\"") })
        assertEquals(standardize(observations), row("normalized").associate {
            value(it, "bssid") to value(it, "z_score").toDouble()
        })
        assertEquals(listOf("0.0", "0.0", "0.0"), row("neighbor").map { value(it, "score") })
        assertEquals(listOf("10.0", "10.0", "10.0"), row("neighbor").map { value(it, "weight") })
        assertEquals(first.position.position.x, value(row("result").single(), "u").toDouble(), 0.0)
        assertEquals(first.position.position.z, value(row("result").single(), "v").toDouble(), 0.0)
    }

    @Test
    fun keepsStaleScanDiagnosticsEvenWhenNoFreshResultsRemain() = runBlocking {
        val directory = temporary.newFolder()
        val diagnostic = WifiScanDiagnostic("aa:00:00:00:00:00", -65, 5180, -2500)
        val provider = PositionProvider({
            WifiScan.Failure(PositionError.SCAN_UNAVAILABLE, listOf(diagnostic))
        }, directory) { dataset }
        val result = provider.getCurrentPosition() as PositionResult.Failure
        assertEquals(PositionError.SCAN_UNAVAILABLE, result.reason)
        val positionFile = checkNotNull(result.trace)
        val scanFile = File(directory, positionFile.name.replaceFirst("position-", "wifi-scan-"))
        assertEquals(listOf(
            "bssid,rssi_dbm,frequency_mhz,timestamp_delta_us",
            "aa:00:00:00:00:00,-65,5180,-2500",
        ), scanFile.readLines())
        assertEquals(2, positionFile.readLines().size)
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
            val provider = PositionProvider({ wifi }, dir) { FingerprintDataset(data, dataset.allowlist) }
            val result = provider.getCurrentPosition() as PositionResult.Failure
            val rows = result.trace!!.readLines()
            assertTrue(rows[1].contains(",failure,$expected,"))
            assertTrue(rows[1].endsWith(",,,"))
            if (expected.startsWith("matching")) {
                assertEquals(3, rows.count { it.contains(",raw,") })
                assertEquals(3, rows.count { it.contains(",normalized,") })
            }
        }
        val unusableDirectory = temporary.newFile()
        var reported = false
        val provider = PositionProvider({ WifiScan.Success(scan) }, unusableDirectory, { reported = true }, fixedClock) {
            dataset
        }
        val expected = PositionProvider({ WifiScan.Success(scan) }, now = fixedClock) { dataset }.getCurrentPosition()
        assertEquals(expected, provider.getCurrentPosition())
        assertTrue(reported)
    }
    private val scan = listOf(-55, -60, -65, -70, -75, -80, -85).mapIndexed { index, rssi ->
        WifiObservation("aa:00:00:00:00:0$index", rssi)
    }
    private val references = listOf(10.0, 20.0, 30.0).map { u ->
        Fingerprint(SvgPosition(u, 2 * u), scan)
    }
    private val dataset = FingerprintDataset(references, scan.map { it.bssid }.toSet())

    @Test
    fun usesCheckedNavigationGraphVersionForPositionResult() = runBlocking {
        val provider = PositionProvider(
            scan = { WifiScan.Success(scan) },
            now = fixedClock,
            outputMapVersion = "reviewed-graph-version",
        ) { dataset }
        val result = (provider.getCurrentPosition() as PositionResult.Success).position
        assertEquals("reviewed-graph-version", result.mapVersion)
        assertEquals(Floor1Map.BUILDING_ID, result.buildingId)
        assertEquals(Floor1Map.COORDINATE_SYSTEM_ID, result.coordinateSystemId)
        assertEquals(20.0, result.position.x, 1e-8)
        assertEquals(40.0, result.position.z, 1e-8)
    }

    @Test
    fun rejectsMalformedOrMismatchedAllowlistBeforeScanning() = runBlocking {
        val source = File(repositoryRoot, "sensor-data/wifi-fingerprint/raw/$FINGERPRINT_ASSET")
        for (allowlist in listOf("{}", "[\"ff:ff:ff:ff:ff:ff\"]")) {
            val provider = PositionProvider({ error("Unexpected scan") }) {
                readFingerprintDataset { if (it == ALLOWLIST_ASSET) allowlist else source.readText() }
            }
            assertEquals(PositionResult.Failure(PositionError.DATASET), provider.getCurrentPosition())
        }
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
        val result = FingerprintMatcher(dataset.copy(fingerprints = matches)).estimate(scan)!!
        // Reversing this fixture gives a z-score RMSE of 2 and an RSSI RMSE of 20 dB.
        val reversedWeight = 1.0 / (2.0 + 0.25 * 20.0 / 10.0 + 0.1)
        assertEquals((100.0 + 50.0 * reversedWeight) / (10.0 + 2.0 * reversedWeight), result.u, 1e-8)
        assertEquals(2 * result.u, result.v, 1e-8)
    }

    @Test
    fun correlatedAliasesDoNotCountAsTwoIndependentMatches() {
        val aliases = listOf(
            WifiObservation("70:a7:41:6b:e9:4a", -65, 5240),
            WifiObservation("72:a7:41:1b:e9:4a", -66, 5240),
        )
        val observations = scan.take(6) + aliases
        val matcher = FingerprintMatcher(FingerprintDataset(
            references.map { it.copy(observations = observations) },
            observations.map { it.bssid }.toSet(),
        ))

        assertTrue(matcher.hasEnoughReferences)
        assertNull(matcher.estimate(scan.take(5) + aliases))
        assertEquals(SvgPosition(20.0, 40.0), matcher.estimate(observations))
    }

    @Test
    fun returnsExplicitResultsAndLoadsReferencesOnce() = runBlocking {
        var loads = 0
        var request = 0
        val provider = PositionProvider(
            scan = {
                when (request++) {
                    0 -> WifiScan.Success(scan)
                    1 -> WifiScan.Success(scan.take(3) + WifiObservation("bb:00:00:00:00:00", -90))
                    else -> WifiScan.Failure(PositionError.SCAN_TIMEOUT)
                }
            },
            loadDataset = { loads++; dataset },
        )
        val result = provider.getCurrentPosition() as PositionResult.Success
        assertEquals(20.0, result.position.position.x, 1e-8)
        assertEquals(40.0, result.position.position.z, 1e-8)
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
        val source = File(repositoryRoot, "sensor-data/wifi-fingerprint/raw/$FINGERPRINT_ASSET")
        assumeTrue(source.isFile)
        val packaged = readFingerprintDataset { File(source.parentFile, it).readText() }
        assertTrue(packaged.fingerprints.size >= 3)
        assertTrue(packaged.fingerprints.groupingBy { it.position }.eachCount().values.any { it > 1 })
        assertTrue(FingerprintMatcher(packaged).hasEnoughReferences)
    }

    @Test
    fun successFollowsTheLocalizationResultSpecification() = runBlocking {
        val provider = PositionProvider({ WifiScan.Success(scan) }, now = fixedClock) { dataset }
        val position = (provider.getCurrentPosition() as PositionResult.Success).position
        val json = Json.parseToJsonElement(position.toJson()).jsonObject
        assertEquals(
            setOf("building_id", "map_version", "coordinate_system_id", "position", "confidence", "timestamp", "unit"),
            json.keys,
        )
        assertEquals("eng5", json.getValue("building_id").jsonPrimitive.content)
        assertEquals("eng5_LOCAL_PENDING", json.getValue("coordinate_system_id").jsonPrimitive.content)
        assertEquals("svg-unit", json.getValue("unit").jsonPrimitive.content)
        assertEquals("2026-12-06T01:02:03.456Z", json.getValue("timestamp").jsonPrimitive.content)
        val point = json.getValue("position").jsonObject
        assertEquals(setOf("x", "z", "floor"), point.keys)
        assertEquals(20.0, point.getValue("x").jsonPrimitive.double, 1e-8)
        assertEquals(40.0, point.getValue("z").jsonPrimitive.double, 1e-8)
        assertEquals(1, point.getValue("floor").jsonPrimitive.int)
        // Three identical references match perfectly.
        assertEquals(1.0, json.getValue("confidence").jsonPrimitive.double, 1e-12)
        assertEquals(position, Position.fromJson(position.toJson()))
    }

    @Test
    fun confidenceStaysInRangeAndFallsWithWorseMatches() {
        val origin = SvgPosition(0.0, 0.0)
        val perfect = List(3) { FingerprintNeighbor(origin, 4, 0.0) }
        val close = List(3) { FingerprintNeighbor(origin, 4, 0.5) }
        val far = List(3) { FingerprintNeighbor(origin, 4, 5.0) }
        assertEquals(1.0, confidence(perfect), 0.0)
        assertTrue(confidence(close) < confidence(perfect))
        assertTrue(confidence(far) < confidence(close))
        assertTrue(confidence(far) > 0.0)
        assertEquals(0.0, confidence(emptyList()), 0.0)
    }

    @Test
    fun mapMetadataMatchesTheFloorOneMapData() {
        val svg = File(repositoryRoot, "data/svg/floor-1.svg")
        val graph = File(repositoryRoot, "data/drafts/floor-1/graph.json")
        assumeTrue(svg.isFile && graph.isFile)
        val text = svg.readText()
        val header = text.substring(text.indexOf("<svg")).substringBefore(">")
        assertTrue(header.contains("data-building-id=\"${Floor1Map.BUILDING_ID}\""))
        assertTrue(header.contains("data-floor=\"${Floor1Map.FLOOR}\""))
        assertTrue(header.contains("data-map-version=\"${Floor1Map.MAP_VERSION}\""))
        val graphJson = Json.parseToJsonElement(graph.readText()).jsonObject
        assertEquals(Floor1Map.BUILDING_ID, graphJson.getValue("building_id").jsonPrimitive.content)
        assertEquals(Floor1Map.MAP_VERSION, graphJson.getValue("map_version").jsonPrimitive.content)
        assertEquals(Floor1Map.COORDINATE_SYSTEM_ID, graphJson.getValue("coordinate_system_id").jsonPrimitive.content)
        assertEquals(Floor1Map.UNIT, graphJson.getValue("unit").jsonPrimitive.content)
    }

    @Test
    fun replayedDatasetScanReturnsValidPositionInsideTheFloor() = runBlocking {
        val source = File(repositoryRoot, "sensor-data/wifi-fingerprint/raw/$FINGERPRINT_ASSET")
        assumeTrue(source.isFile)
        val packaged = readFingerprintDataset { File(source.parentFile, it).readText() }
        val sample = packaged.fingerprints.first()
        val provider = PositionProvider({ WifiScan.Success(sample.observations) }, now = fixedClock) { packaged }
        val position = (provider.getCurrentPosition() as PositionResult.Success).position
        assertEquals(1, position.position.floor)
        assertTrue(position.position.x in 0.0..1122.6667)
        assertTrue(position.position.z in 0.0..793.62665)
        assertTrue(position.confidence in 0.0..1.0)
    }

    private val repositoryRoot = File(System.getProperty("repositoryRoot") ?: "../..")
    private val fixedClock = { Instant.parse("2026-12-06T01:02:03.456789Z") }
}
