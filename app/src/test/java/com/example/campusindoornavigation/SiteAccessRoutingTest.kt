package com.example.campusindoornavigation

import com.example.campusindoornavigation.routing.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class SiteAccessRoutingTest {
    private val assets = File(System.getProperty("repositoryRoot"), "app/src/main/assets/navigation")
    private val graph = RouteJson.decodeGraph(File(assets, "graph.json").readText())
    private val places = RouteJson.decodeDestinations(File(assets, "destinations.json").readText())
    private val planner = RoutePlanner(places, allowDraftSvgUnits = true)

    private fun start(id: String): RouteStart {
        val node = graph.nodes.single { it.id == id }
        return RouteStart(graph.buildingId, graph.mapVersion, graph.coordinateSystemId,
            RoutePosition(node.x, node.z, node.floor), 0.5, "2026-12-11T00:00:00Z")
    }

    @Test
    fun sitePolicyAndPublicFlagsAreDecoded() {
        assertEquals("conservative_public", graph.siteAccess?.profile)
        assertEquals(45, graph.siteAccess?.excludedEdges?.size)
        assertEquals(31, graph.siteAccess?.blockedNodeIds?.size)
        assertEquals(37, graph.nodes.count { !it.publicNavigation })
        assertEquals(31, places.locations.count { !it.publicNavigation })
        assertFalse(graph.edges.any { edge ->
            graph.siteAccess!!.excludedEdges.any { setOf(it.a, it.b) == setOf(edge.a, edge.b) }
        })
    }

    @Test
    fun closedStartDestinationAndRouteAreRejected() {
        val result = planner.findRouteDetailed(graph, start("ENTRANCE-A-W"), "L_A129", "any")
        assertEquals(RouteSearchResult.PositionFailure(RoutePositionError.NO_SAFE_MATCH), result)
        assertThrows(IllegalArgumentException::class.java) {
            planner.findRouteDetailed(graph, start("F1-C-003"), "L_ENTRANCE-A-W", "any")
        }
        val closed = graph.nodes.single { it.id == "ENTRANCE-A-W" }
        val invalid = Route(graph.buildingId, graph.mapVersion, graph.coordinateSystemId,
            "any", listOf(closed), 0.0, listOf(1), emptyList())
        assertFalse(RouteValidator.isValid(graph, invalid, closed.id, closed.id, "any"))
    }

    @Test
    fun directMatchDoesNotCrossAClosedGate() {
        val gate = graph.siteAccess!!.excludedEdges.single {
            setOf(it.a, it.b) == setOf("F1-C-002", "F1-C-018")
        }
        val from = graph.nodes.single { it.id == gate.a }
        val to = graph.nodes.single { it.id == gate.b }
        val geometry = RouteGeometry.fromSvg(graph,
            (1..5).map { RouteFloorSvg(it, File(assets, "svg/floor-$it.svg").readText()) })
        val position = RoutePosition(from.x, from.z, 1)
        assertEquals(to, geometry.match(position, listOf(to)))
        assertNull(geometry.match(position, listOf(to), listOf(gate)))
    }
}
