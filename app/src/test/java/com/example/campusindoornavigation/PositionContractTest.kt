package com.example.campusindoornavigation

import com.example.campusindoornavigation.routing.RouteJson
import com.example.campusindoornavigation.routing.RoutePlanner
import com.example.fingerprintlocalization.Position
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Checks that the positioning library's result is accepted by `:app`'s route contract. */
class PositionContractTest {
    private val root = File(System.getProperty("repositoryRoot") ?: "..")
    private val graphFile = File(root, "app/src/main/assets/navigation/graph.json")
    private val destinationsFile = File(root, "app/src/main/assets/navigation/destinations.json")
    private val sourceGraphFile = File(root, "data/drafts/floor-1/graph.json")
    private val graph by lazy { RouteJson.decodeGraph(graphFile.readText()) }

    private fun libraryPosition(x: Double, z: Double) = Position(
        buildingId = "eng5",
        mapVersion = graph.mapVersion,
        coordinateSystemId = "eng5_LOCAL_PENDING",
        position = Position.Coordinates(x, z, 1),
        confidence = 0.42,
        timestamp = "2026-12-06T01:02:03.456Z",
        unit = "svg-unit",
    )

    @Test
    fun routeJsonDecodesTheLibraryPosition() {
        val start = RouteJson.decodeStart(libraryPosition(123.5, 456.25).toJson())
        assertEquals("eng5", start.buildingId)
        assertEquals("eng5_LOCAL_PENDING", start.coordinateSystemId)
        assertEquals(123.5, start.position.x, 0.0)
        assertEquals(456.25, start.position.z, 0.0)
        assertEquals(1, start.position.floor)
        assertEquals(0.42, start.confidence, 0.0)
    }

    @Test
    fun routePlannerAcceptsLibraryPositionMetadata() {
        assumeTrue(graphFile.isFile && destinationsFile.isFile)
        val planner = RoutePlanner(RouteJson.decodeDestinations(destinationsFile.readText()), allowDraftSvgUnits = true)
        val destination = RouteJson.decodeDestinations(destinationsFile.readText()).locations.first {
            it.publicNavigation && graph.nodes.first { n -> n.id == it.nodeId }.publicNavigation
        }

        // A position on a graph node routes; metadata, confidence and timestamp all pass validation.
        val node = graph.nodes.first { it.id == destination.nodeId }
        val onNode = RouteJson.decodeStart(libraryPosition(node.x, node.z).toJson())
        assertNotNull(planner.findRoute(graph, onNode, destination.id, "any"))

        // A KNN position between nodes is valid input; it needs node matching before routing.
        val between = RouteJson.decodeStart(libraryPosition(node.x + 0.5, node.z + 0.5).toJson())
        assertNull(planner.findRoute(graph, between, destination.id, "any"))
    }

    @Test
    fun firstFloorLocalizationCoordinatesStillMatchTheReviewedGraph() {
        val source = RouteJson.decodeGraph(sourceGraphFile.readText())
        val current = graph.nodes.filter { it.floor == 1 }.associateBy { it.id }
        assertEquals(source.nodes.size, current.size)
        for (node in source.nodes) {
            val mapped = current[node.id]
            assertNotNull(mapped)
            assertEquals(node.x, mapped!!.x, 0.0)
            assertEquals(node.z, mapped.z, 0.0)
        }
        assertEquals(source.coordinateSystemId, graph.coordinateSystemId)
        assertTrue(graph.mapVersion != source.mapVersion)
    }
}
