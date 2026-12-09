package com.example.campusindoornavigation

import com.example.campusindoornavigation.routing.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class BuildingNavigationTest {
    @Test
    fun packagedGraphRoutesLocallyAndKeepsUnconfirmedConnectionsClosed() {
        val assets = File(System.getProperty("repositoryRoot"), "app/src/main/assets/navigation")
        val graph = RouteJson.decodeGraph(File(assets, "graph.json").readText())
        val places = RouteJson.decodeDestinations(File(assets, "destinations.json").readText())
        val planner = RoutePlanner(places, allowDraftSvgUnits = true)
        fun route(from: String, to: String, mode: String = "any"): Route? {
            val entrance = graph.nodes.single { it.id == from }
            val start = RouteStart(graph.buildingId, graph.mapVersion, graph.coordinateSystemId,
                RoutePosition(entrance.x, entrance.z, entrance.floor), 1.0, "2026-12-08T00:00:00Z")
            return planner.findRoute(graph, start, places.locations.first { it.nodeId == to }.id, mode)
        }
        assertNotNull(route("ENTRANCE-A-W", "A125"))
        assertNotNull(route("F4-EXIT-A-W", "A417"))
        for (mode in listOf("any", "stair", "elev")) {
            assertNull(route("ENTRANCE-A-W", "A417", mode))
            assertNull(route("F4-EXIT-A-W", "A125", mode))
            assertNull(route("F4-EXIT-A-W", "F5-RF-MACHINE", mode))
        }
    }
}
