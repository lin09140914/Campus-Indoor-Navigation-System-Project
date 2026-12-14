package com.example.campusindoornavigation

import com.example.campusindoornavigation.routing.RouteFloorSvg
import com.example.campusindoornavigation.routing.RouteGeometry
import com.example.campusindoornavigation.routing.RouteJson
import com.example.campusindoornavigation.routing.RoutePlanner
import com.example.campusindoornavigation.routing.RoutePositionError
import com.example.campusindoornavigation.routing.RouteSearchResult
import com.example.fingerprintlocalization.Position
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Replays the 11 saved 1F Wi-Fi results through the main app's path: LocatedStart -> findRouteDetailed().
 * Reads the packaged building Graph and SVGs, so it checks the current map version and geometry.
 */
class LocatedRoutingTest {
    private val root = File(System.getProperty("repositoryRoot") ?: "..")
    private val assets = File(root, "app/src/main/assets/navigation")
    private val graph = RouteJson.decodeGraph(File(assets, "graph.json").readText())
    private val destinations = RouteJson.decodeDestinations(File(assets, "destinations.json").readText())
    private val planner = RoutePlanner(
        destinations,
        allowDraftSvgUnits = true,
        geometry = RouteGeometry.fromSvg(
            graph,
            (1..5).map { RouteFloorSvg(it, File(assets, "svg/floor-$it.svg").readText()) }
        )
    )

    private fun position(x: Double, z: Double, version: String = graph.mapVersion) = Position(
        buildingId = "eng5",
        mapVersion = version,
        coordinateSystemId = "eng5_LOCAL_PENDING",
        position = Position.Coordinates(x, z, 1),
        confidence = 0.5, // placeholder: the CSV has no confidence
        timestamp = "2026-12-08T03:11:29.349Z",
        unit = "svg-unit",
    )

    // The result row of a trace CSV: row_type = result, last two columns are u (x) and v (z).
    private fun resultOf(file: File): Pair<Double, Double> {
        val row = file.readLines().first { it.split(",").getOrNull(2) == "result" }.split(",")
        return row[16].toDouble() to row[17].toDouble()
    }

    @Test
    fun savedTracesRouteFromTheLocatedPosition() {
        val traces = File(root, "sensor-data/position-traces/2026-12-08")
            .listFiles { f -> f.name.startsWith("position-") && f.name.endsWith(".csv") }!!.sortedBy { it.name }
        assertEquals(11, traces.size)
        var found = 0
        var unsafe = 0
        for (file in traces) {
            val (x, z) = resultOf(file)
            val start = LocatedStart.toRouteStart(position(x, z), graph)
            val outcome = planner.findRouteDetailed(graph, start, "L_A129", "any")
            println("TRACE ${file.name.removePrefix("position-").take(8)} x=$x z=$z -> " + when (outcome) {
                is RouteSearchResult.Success ->
                    "route ${outcome.matchKind}, ${outcome.route.path.size} nodes, JSON ${RouteJson.encodeRoute(outcome.route).take(60)}…"
                is RouteSearchResult.PositionFailure -> {
                    assertEquals(RoutePositionError.NO_SAFE_MATCH, outcome.reason)
                    assertTrue(file.name.startsWith("position-453be76d"))
                    unsafe++
                    "position failure ${outcome.reason}"
                }
                RouteSearchResult.NoRoute -> "no route"
            })
            if (outcome is RouteSearchResult.Success) found++
            assertTrue("Unexpected NoRoute for ${file.name}", outcome != RouteSearchResult.NoRoute)
        }
        assertEquals(10, found)
        assertEquals(1, unsafe)
    }

    @Test
    fun unknownLocalizationVersionIsRejected() {
        val error = runCatching { LocatedStart.toRouteStart(position(866.0, 322.0, "some-other-version"), graph) }
        assertTrue(error.exceptionOrNull() is IllegalArgumentException)
    }

    @Test
    fun savedTracesNavigateToEveryTargetFloorInAllModes() {
        val traces = File(root, "sensor-data/position-traces/2026-12-08")
            .listFiles { f -> f.name.startsWith("position-") && f.name.endsWith(".csv") }!!.sortedBy { it.name }
        assertEquals(11, traces.size)
        val targets = listOf("L_B105", "L_A211", "L_A309", "L_A417")
        for (mode in listOf("any", "stair", "elev")) {
            for ((index, target) in targets.withIndex()) {
                var routed = 0
                var unsafe = 0
                var noRoute = 0
                for (file in traces) {
                    val (x, z) = resultOf(file)
                    val start = LocatedStart.toRouteStart(position(x, z), graph)
                    when (val outcome = planner.findRouteDetailed(graph, start, target, mode)) {
                        is RouteSearchResult.Success -> {
                            routed++
                            assertEquals(1, outcome.route.path.first().floor)
                            assertEquals(index + 1, outcome.route.path.last().floor)
                            assertEquals(index, outcome.route.transitions.size)
                            assertTrue(outcome.route.transitions.all {
                                (mode != "stair" || it.kind != "elev") &&
                                    (mode != "elev" || it.kind != "stair")
                            })
                        }
                        is RouteSearchResult.PositionFailure -> {
                            assertEquals(RoutePositionError.NO_SAFE_MATCH, outcome.reason)
                            assertTrue(file.name.startsWith("position-453be76d"))
                            unsafe++
                        }
                        RouteSearchResult.NoRoute -> noRoute++
                    }
                }
                println("BASELINE $mode ${index + 1}F routed=$routed unsafe=$unsafe noRoute=$noRoute")
                assertEquals(10, routed)
                assertEquals(1, unsafe)
                assertEquals(0, noRoute)
            }
        }
    }
}
