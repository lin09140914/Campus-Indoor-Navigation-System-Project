package com.example.fingerprintlocalization

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PositionTraceReplayTest {
    @get:Rule val temporary = TemporaryFolder()

    private val scan = listOf(-60, -65, -70, -75, -80, -85, -90).mapIndexed { index, rssi ->
        WifiObservation("aa:00:00:00:00:0$index", rssi)
    }
    private val dataset = FingerprintDataset(
        listOf(10.0, 20.0, 30.0).map { Fingerprint(SvgPosition(it, 2 * it), scan) },
        scan.map { it.bssid }.toSet(),
    )

    @Test
    fun replaysLegacyAndExtendedTracesWithEquivalentResults() = runBlocking {
        val retained = scan.first().copy(bssid = "  AA:00:00:00:00:00  ")
        val excluded = WifiObservation("bb:00:00:00:00:00", -10)
        val observations = scan.drop(1) + retained + retained + excluded
        val provider = PositionProvider({ WifiScan.Success(observations) }, temporary.newFolder()) { dataset }
        val result = provider.getCurrentPosition() as PositionResult.Success
        val rows = result.trace!!.readLines()
        val header = rows.first().split(',')
        val normalized = rows.filter { ",normalized," in it }.associate { row ->
            val cells = row.split(',')
            cells[header.indexOf("bssid")] to cells[header.indexOf("z_score")].toDouble()
        }
        assertEquals(standardize(scan), normalized)
        val legacy = rows.joinToString("\n") { it.substringBeforeLast(',') }
        val extended = PositionTraceReplay.fromCsv(rows.joinToString("\n")) { dataset }
        val previous = PositionTraceReplay.fromCsv(legacy) { dataset }
        assertEquals(observations.size, extended.signalCount)
        assertEquals(previous.signalCount, extended.signalCount)
        val baseline = PositionProvider({ WifiScan.Success(scan) }) { dataset }.getCurrentPosition()
            as PositionResult.Success
        for (replay in listOf(previous, extended)) {
            val replayed = replay.getCurrentPosition() as PositionResult.Success
            assertEquals(baseline.position.copy(timestamp = replayed.position.timestamp), replayed.position)
        }
        assertEquals(List(scan.size + 1) { "true" } + "false",
            rows.filter { ",raw," in it }.map { it.substringAfterLast(',') })
    }

    @Test
    fun offlineReplayReevaluatesAFieldFailureAndWritesOnlyTheNewPositionTrace() = runBlocking {
        val fieldDir = temporary.newFolder()
        val excluded = WifiObservation("bb:00:00:00:00:00", -10)
        val fieldResult = PositionProvider({ WifiScan.Success(scan + excluded) }, fieldDir) {
            dataset.copy(allowlist = setOf(excluded.bssid))
        }.getCurrentPosition() as PositionResult.Failure
        val source = checkNotNull(fieldResult.trace)
        val csv = source.readText()
        assertThrows(IllegalArgumentException::class.java) { PositionTraceReplay.fromCsv(csv) { dataset } }

        val replayDir = temporary.newFolder()
        val replay = PositionTraceReplay.forOfflineTest(csv, replayDir) { dataset }
            .getCurrentPosition() as PositionResult.Success
        val live = PositionProvider({ WifiScan.Success(scan) }) { dataset }
            .getCurrentPosition() as PositionResult.Success
        assertEquals(live.position.copy(timestamp = replay.position.timestamp), replay.position)
        val replayTrace = checkNotNull(replay.trace)
        assertNotEquals(source.name, replayTrace.name)
        assertEquals(listOf(replayTrace.name), replayDir.list()?.toList())
        assertEquals(csv, source.readText())
    }

    @Test
    fun offlineReplayReportsInsufficientSignalsAndRejectsInvalidInput() = runBlocking {
        val fieldDir = temporary.newFolder()
        val fieldResult = PositionProvider({ WifiScan.Success(scan.take(1)) }, fieldDir) { dataset }
            .getCurrentPosition() as PositionResult.Failure
        val csv = checkNotNull(fieldResult.trace).readText()
        val replayDir = temporary.newFolder()
        val replay = PositionTraceReplay.forOfflineTest(csv, replayDir) { dataset }
            .getCurrentPosition() as PositionResult.Failure
        assertEquals(PositionError.INSUFFICIENT_SIGNALS, replay.reason)
        assertEquals(listOf(checkNotNull(replay.trace).name), replayDir.list()?.toList())
        assertThrows(IllegalArgumentException::class.java) {
            PositionTraceReplay.forOfflineTest(csv.replace(",-60,", ",invalid,"), replayDir) { dataset }
        }
        assertThrows(IllegalArgumentException::class.java) {
            PositionTraceReplay.forOfflineTest("bssid,rssi_dbm\n${scan.first().bssid},-60", replayDir) { dataset }
        }
        Unit
    }
}
