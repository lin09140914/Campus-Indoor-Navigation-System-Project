package com.example.campusindoornavigation

import com.example.campusindoornavigation.routing.*
import java.io.File
import org.junit.Assert.*
import org.junit.Test

class BuildingNavigationTest {
    private val assets = File(System.getProperty("repositoryRoot"), "app/src/main/assets/navigation")
    private val graph = RouteJson.decodeGraph(File(assets, "graph.json").readText())
    private val places = RouteJson.decodeDestinations(File(assets, "destinations.json").readText())
    private val planner = RoutePlanner(places, allowDraftSvgUnits = true)

    @Test
    fun destinationMenuExcludesClosedPlacesAndDemoMustBeExplicit() {
        val menu = parseDestinations(File(assets, "destinations.json").readText())
        assertEquals(153, menu.size)
        assertFalse(menu.any { it.id == "L_ENTRANCE-A-W" })
        assertEquals(places.locations.filter { it.publicNavigation }.map { it.id }.toSet(),
            menu.map { it.id }.toSet())
        assertThrows(IllegalArgumentException::class.java) {
            NavigationRequest("L_B105", "any", NavigationStartMode.LOCATED)
        }
        assertEquals(NavigationStartMode.DEMO,
            NavigationRequest("L_B105", "any", NavigationStartMode.DEMO).startMode)
    }

    private fun route(destinationId: String, mode: String): Route? {
        val node = graph.nodes.single { it.id == "F1-C-003" }
        val start = RouteStart(graph.buildingId, graph.mapVersion, graph.coordinateSystemId,
            RoutePosition(node.x, node.z, node.floor), 1.0, "2026-12-11T00:00:00Z")
        return planner.findRoute(graph, start, destinationId, mode)
    }

    @Test
    fun publicFirstFloorStartRoutesToAllReachableDestinationsInAllModes() {
        val publicPlaces = places.locations.filter { it.floor in 1..4 && it.publicNavigation }
        for (mode in listOf("any", "stair", "elev")) {
            val counts = (1..4).map { floor ->
                publicPlaces.filter { it.floor == floor }.count { destination ->
                    val r = route(destination.id, mode) ?: return@count false
                    assertEquals(1, r.floors.first())
                    assertEquals(floor, r.path.last().floor)
                    assertTrue(RouteValidator.isValid(graph, r, r.path.first().id, r.path.last().id, mode))
                    assertTrue(r.transitions.all { (mode != "stair" || it.kind != "elev") &&
                        (mode != "elev" || it.kind != "stair") })
                    true
                }
            }
            assertEquals(if (mode == "elev") listOf(25, 34, 34, 39) else listOf(27, 34, 34, 39), counts)
            assertNull(route("L_F5-STAIR-A-EAST", mode))
        }
    }
}
