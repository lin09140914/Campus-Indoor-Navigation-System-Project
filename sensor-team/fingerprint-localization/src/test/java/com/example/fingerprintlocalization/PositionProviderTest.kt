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
        assertEquals(first.position.position.x, value(row("result").single(), "u").toDouble(), 0.0)
        assertEquals(first.position.position.z, value(row("result").single(), "v").toDouble(), 0.0)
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
        val provider = PositionProvider({ WifiScan.Success(scan) }, unusableDirectory, { reported = true }, fixedClock) {
            references
        }
        val expected = PositionProvider({ WifiScan.Success(scan) }, now = fixedClock) { references }.getCurrentPosition()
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
        assertEquals(20.0, result.position.position.x, 1e-8)
        assertEquals(40.0, result.position.position.z, 1e-8)
        assertEquals(PositionResult.Failure(PositionError.INSUFFICIENT_SIGNALS), provider.getCurrentPosition())
        assertEquals(PositionResult.Failure(PositionError.SCAN_TIMEOUT), provider.getCurrentPosition())
        assertEquals(1, loads)
    }

    @Test
    fun serializesLocalizationResultAndPassesThroughOptionalMetadata() = runBlocking {
        val provider = PositionProvider({ WifiScan.Success(scan) }) { references }
        val started = Instant.now()
        val defaultFix = (provider.getCurrentPosition() as PositionResult.Success).localization
        val finished = Instant.now()
        val json = Json.parseToJsonElement(Json.encodeToString(defaultFix)).jsonObject
        assertEquals(
            setOf("building_id", "map_version", "coordinate_system_id", "position", "confidence", "timestamp"),
            json.keys,
        )
        assertEquals("\"eng5\"", json.getValue("building_id").toString())
        assertEquals("\"1.1\"", json.getValue("map_version").toString())
        assertEquals("\"1.1\"", json.getValue("coordinate_system_id").toString())
        val position = json.getValue("position").jsonObject
        assertEquals(setOf("x", "z", "floor"), position.keys)
        assertEquals("20.0", position.getValue("x").toString())
        assertEquals("40.0", position.getValue("z").toString())
        assertEquals("1", position.getValue("floor").toString())
        assertEquals("0.0", json.getValue("confidence").toString())
        val timestamp = json.getValue("timestamp").jsonPrimitive.content
        assertTrue(timestamp.endsWith("Z"))
        assertTrue(Instant.parse(timestamp) in started..finished)

        val partial = (provider.getCurrentPosition(PositionOptions(mapVersion = "draft / 2")) as PositionResult.Success)
            .localization
        assertEquals(defaultFix.copy(mapVersion = "draft / 2", timestamp = partial.timestamp), partial)

        val custom = (provider.getCurrentPosition(PositionOptions("B / 2", "", "svg:local")) as PositionResult.Success)
            .localization
        assertEquals(
            defaultFix.copy(buildingId = "B / 2", mapVersion = "", coordinateSystemId = "svg:local",
                timestamp = custom.timestamp),
            custom,
        )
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
        val fingerprints = parseFingerprints(source.readText())
        assertTrue(fingerprints.size >= 3)
        assertTrue(fingerprints.groupingBy { it.position }.eachCount().values.any { it > 1 })
        assertTrue(FingerprintMatcher(fingerprints).hasEnoughReferences)
    }

    @Test
    fun successFollowsTheLocalizationResultSpecification() = runBlocking {
        val provider = PositionProvider({ WifiScan.Success(scan) }, now = fixedClock) { references }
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
        val fingerprints = parseFingerprints(source.readText())
        val sample = fingerprints.first()
        val provider = PositionProvider({ WifiScan.Success(sample.observations) }, now = fixedClock) { fingerprints }
        val position = (provider.getCurrentPosition() as PositionResult.Success).position
        assertEquals(1, position.position.floor)
        assertTrue(position.position.x in 0.0..1122.6667)
        assertTrue(position.position.z in 0.0..793.62665)
        assertTrue(position.confidence in 0.0..1.0)
    }

    private val repositoryRoot = File(System.getProperty("repositoryRoot") ?: "../..")
    private val fixedClock = { Instant.parse("2026-12-06T01:02:03.456789Z") }
}
