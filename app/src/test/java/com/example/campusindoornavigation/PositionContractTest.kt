package com.example.campusindoornavigation

import com.example.campusindoornavigation.routing.RouteJson
import com.example.campusindoornavigation.routing.RoutePlanner
import com.example.fingerprintlocalization.Position
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Checks that the positioning library's result is accepted by `:app`'s route contract. */
class PositionContractTest {
    private val root = File(System.getProperty("repositoryRoot") ?: "..")
    private val graphFile = File(root, "data/drafts/floor-1/graph.json")
    private val destinationsFile = File(root, "data/drafts/floor-1/destinations.json")

    private fun libraryPosition(x: Double, z: Double) = Position(
        buildingId = "eng5",
        mapVersion = "2026-12-05-eng5-node-dedup-draft1",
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
        val graph = RouteJson.decodeGraph(graphFile.readText())
        val planner = RoutePlanner(RouteJson.decodeDestinations(destinationsFile.readText()), allowDraftSvgUnits = true)
        val destination = RouteJson.decodeDestinations(destinationsFile.readText()).locations.first().id

        // A position on a graph node routes; metadata, confidence and timestamp all pass validation.
        val node = graph.nodes.first()
        val onNode = RouteJson.decodeStart(libraryPosition(node.x, node.z).toJson())
        assertNotNull(planner.findRoute(graph, onNode, destination, "any"))

        // A KNN position between nodes is valid input; it needs node matching before routing.
        val between = RouteJson.decodeStart(libraryPosition(node.x + 0.5, node.z + 0.5).toJson())
        assertNull(planner.findRoute(graph, between, destination, "any"))
    }
}
