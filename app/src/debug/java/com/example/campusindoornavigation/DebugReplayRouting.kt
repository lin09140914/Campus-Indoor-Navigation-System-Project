package com.example.campusindoornavigation

import android.content.res.AssetManager
import com.example.campusindoornavigation.routing.Route
import com.example.campusindoornavigation.routing.RouteDestinations
import com.example.campusindoornavigation.routing.RouteFloorSvg
import com.example.campusindoornavigation.routing.RouteGeometry
import com.example.campusindoornavigation.routing.RouteGraph
import com.example.campusindoornavigation.routing.RouteJson
import com.example.campusindoornavigation.routing.RouteLocation
import com.example.campusindoornavigation.routing.RouteNode
import com.example.campusindoornavigation.routing.RoutePlanner
import com.example.campusindoornavigation.routing.RoutePosition
import com.example.campusindoornavigation.routing.RouteStart
import com.example.campusindoornavigation.routing.RouteValidator
import kotlin.math.hypot

/** Uses the real routing models for a debug-only 1F replay against the local test building graph. */
internal class DebugReplayRouting(private val assets: AssetManager) {
    private val directory = "navigation-test"
    private fun read(name: String) = assets.open("$directory/$name").bufferedReader().use { it.readText() }

    private val graph: RouteGraph = RouteJson.decodeGraph(read("graph.json"))
    private val sourceFloorGraph: RouteGraph = RouteJson.decodeGraph(read("source-floor-1-graph.json"))
    private val destinations: RouteDestinations = RouteJson.decodeDestinations(read("destinations.json"))
    private val floorSvg = read("svg/floor-1.svg")
    private val nodesById = graph.nodes.associateBy { it.id }
    private val floorGraph = graph.copy(
        nodes = graph.nodes.filter { it.floor == 1 },
        edges = graph.edges.filter { edge ->
            nodesById[edge.a]?.floor == 1 && nodesById[edge.b]?.floor == 1
        },
    )
    private val geometry: RouteGeometry
    private val planner = RoutePlanner(destinations, allowDraftSvgUnits = true)

    val locations: List<RouteLocation> = destinations.locations.sortedWith(
        compareBy<RouteLocation> { it.floor }.thenBy { it.name }.thenBy { it.id }
    )

    init {
        require(graph.nodes.size == 540 && graph.edges.size == 565 &&
            graph.edges.count { it.kind != "walk" } == 15) { "Debug test Graph is not the expected 540/565 bundle" }
        require(graph.buildingId == sourceFloorGraph.buildingId &&
            graph.coordinateSystemId == sourceFloorGraph.coordinateSystemId &&
            graph.unit == sourceFloorGraph.unit && graph.status == sourceFloorGraph.status &&
            sourceFloorGraph.nodes.all { it.floor == 1 } &&
            floorGraph.nodes.toSet() == sourceFloorGraph.nodes.toSet() &&
            floorGraph.edges.toSet() == sourceFloorGraph.edges.toSet()) {
            "1F source coordinates or edges differ from the building Graph"
        }
        require(destinations.buildingId == graph.buildingId && destinations.mapVersion == graph.mapVersion) {
            "Destination / Graph metadata mismatch"
        }
        require(graph.edges.none { edge ->
            nodesById[edge.a]?.floor == 5 && nodesById[edge.b]?.floor != 5 ||
                nodesById[edge.b]?.floor == 5 && nodesById[edge.a]?.floor != 5
        }) { "RF cross-floor access must remain blocked" }
        geometry = RouteGeometry.fromSvg(floorGraph, listOf(RouteFloorSvg(1, floorSvg)))
    }

    fun route(start: RouteStart, destinationId: String, mode: String): DebugRouteResult {
        require(start.buildingId == sourceFloorGraph.buildingId &&
            start.mapVersion == sourceFloorGraph.mapVersion &&
            start.coordinateSystemId == sourceFloorGraph.coordinateSystemId &&
            start.position.floor == 1 && start.position.x.isFinite() && start.position.z.isFinite()) {
            "Replay position is not in the validated 1F source coordinate system"
        }
        val destination = requireNotNull(destinations.locations.find { it.id == destinationId }) {
            "Unknown destination: $destinationId"
        }
        val matched = geometry.match(start.position, floorGraph.nodes)
            ?: return DebugRouteResult(null, null, null, null, "No walkable 1F node matched")
        val adapted = start.copy(
            mapVersion = graph.mapVersion,
            position = RoutePosition(matched.x, matched.z, matched.floor),
        )
        val route = planner.findRoute(graph, adapted, destinationId, mode)
        val valid = route?.let { RouteValidator.isValid(graph, it, matched.id, destination.nodeId, mode) }
        check(valid != false) { "RouteValidator rejected the planned route" }
        return DebugRouteResult(
            matched,
            hypot(start.position.x - matched.x, start.position.z - matched.z),
            route,
            valid,
            if (route == null) "Destination unreachable in $mode mode" else null,
        )
    }

    fun annotatedSvg(recordedX: Double, recordedZ: Double, matched: RouteNode?): String {
        require(recordedX.isFinite() && recordedZ.isFinite()) { "Invalid recorded CSV coordinate" }
        val markers = buildString {
            if (matched != null) {
                append("<circle cx=\"${matched.x}\" cy=\"${matched.z}\" r=\"17\" fill=\"#f59e0b\" fill-opacity=\"0.65\" stroke=\"#111827\" stroke-width=\"4\"/>")
            }
            append("<circle cx=\"$recordedX\" cy=\"$recordedZ\" r=\"25\" fill=\"none\" stroke=\"#06b6d4\" stroke-width=\"6\"/>")
            append("<circle cx=\"$recordedX\" cy=\"$recordedZ\" r=\"5\" fill=\"#06b6d4\"/>")
        }
        check(floorSvg.contains("</svg>")) { "1F SVG is incomplete" }
        return floorSvg.replace("</svg>", "$markers</svg>")
    }

    fun plainSvg(): String = floorSvg
}

internal data class DebugRouteResult(
    val matched: RouteNode?,
    val matchingDistance: Double?,
    val route: Route?,
    val validated: Boolean?,
    val error: String?,
)
