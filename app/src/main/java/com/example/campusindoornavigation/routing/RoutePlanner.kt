package com.example.campusindoornavigation.routing

import java.time.Instant
import java.util.PriorityQueue
import kotlin.math.hypot

// Routing-owned models. JSON field names are handled by RouteJson.
data class RouteNode(val id: String, val x: Double, val z: Double, val floor: Int, val type: String,
                     val publicNavigation: Boolean = true)
data class RouteEdge(val a: String, val b: String, val w: Double, val kind: String)
data class RouteSiteAccess(val profile: String, val excludedEdges: List<RouteEdge>,
                           val blockedNodeIds: Set<String> = emptySet())
data class RouteGraph(
    val buildingId: String, val mapVersion: String, val coordinateSystemId: String,
    val nodes: List<RouteNode>, val edges: List<RouteEdge>,
    val unit: String? = null, val status: String? = null, val siteAccess: RouteSiteAccess? = null
)
data class RouteLocation(val id: String, val name: String, val floor: Int, val nodeId: String, val category: String,
                         val publicNavigation: Boolean = true)
data class RouteDestinations(val buildingId: String, val mapVersion: String, val locations: List<RouteLocation>)
data class RoutePosition(val x: Double, val z: Double, val floor: Int)
data class RouteStart(
    val buildingId: String, val mapVersion: String, val coordinateSystemId: String,
    val position: RoutePosition, val confidence: Double, val timestamp: String
)
data class RouteTransition(val from: String, val to: String, val kind: String)
data class Route(
    val buildingId: String, val mapVersion: String, val coordinateSystemId: String, val mode: String,
    val path: List<RouteNode>, val length: Double, val floors: List<Int>, val transitions: List<RouteTransition>
)

/** Detailed outcome for UI callers; legacy findRoute still returns Route? . */
enum class RouteMatchKind { EXACT, DIRECT, ROOM_DOOR }
enum class RoutePositionError { INVALID_AREA, AMBIGUOUS_NODE, NO_SAFE_MATCH }
data class RouteApproach(val node:RouteNode,val length:Double,val points:List<RoutePosition>)
sealed interface RouteSearchResult {
    data class Success(val route: Route, val matchKind: RouteMatchKind, val approach: RouteApproach? = null) : RouteSearchResult
    data class PositionFailure(val reason: RoutePositionError) : RouteSearchResult
    object NoRoute : RouteSearchResult
}

private val modes = setOf("any", "stair", "elev")
private val kinds = setOf("walk", "stair", "elev")
private val nodeTypes = kinds + "door"
private val categories = setOf("room", "entrance", "facility", "stair", "elev", "other")
private fun permits(mode: String, kind: String) =
    !(mode == "stair" && kind == "elev" || mode == "elev" && kind == "stair")
private fun distance(a: RouteNode, b: RouteNode) = hypot(a.x - b.x, a.z - b.z)

/** Off-node starts require matching geometry. Without geometry, keep legacy exact-node behavior.
 * Invalid input throws IllegalArgumentException; no safe route returns null.
 */
class RoutePlanner(private val destinations: RouteDestinations, private val allowDraftSvgUnits: Boolean = false,
                   private val geometry: RouteGeometry? = null) {
    fun findRoute(graph: RouteGraph, start: RouteStart, destinationId: String, mode: String): Route? =
        (findRouteDetailed(graph, start, destinationId, mode) as? RouteSearchResult.Success)?.route

    fun findRouteDetailed(graph: RouteGraph, start: RouteStart, destinationId: String, mode: String): RouteSearchResult {
        require(mode in modes) { "Invalid mode: $mode" }
        geometry?.requireMatches(graph)
        val index = GraphIndex(graph, geometry)
        val draft = graph.status == "draft" || graph.unit == "svg-unit" || graph.coordinateSystemId.endsWith("_PENDING")
        require(!draft || (allowDraftSvgUnits && graph.unit == "svg-unit" && graph.status == "draft")) { "Uncalibrated graph: explicit draft mode required" }
        require(draft || graph.unit == null || graph.unit == "m") { "Unsupported graph unit" }
        require(start.buildingId == graph.buildingId && start.mapVersion == graph.mapVersion &&
            start.coordinateSystemId == graph.coordinateSystemId) { "Start / Graph metadata mismatch" }
        require(destinations.buildingId == graph.buildingId && destinations.mapVersion == graph.mapVersion) {
            "Destination / Graph metadata mismatch"
        }
        require(start.position.x.isFinite() && start.position.z.isFinite() && start.position.floor != 0 &&
            start.confidence in 0.0..1.0 && start.timestamp.endsWith("Z") &&
            runCatching { Instant.parse(start.timestamp) }.isSuccess) { "Invalid localization result" }
        val locations = destinations.locations.associateBy { it.id }
        require(locations.size == destinations.locations.size) { "Duplicate destination ID" }
        for (location in locations.values) {
            require(location.id.isNotBlank() && location.name.isNotBlank() && location.category in categories &&
                index.nodes[location.nodeId]?.floor == location.floor) { "Invalid destination: ${location.id}" }
        }
        val goal = requireNotNull(locations[destinationId]) { "Unknown destination: $destinationId" }
        require(goal.publicNavigation && index.isPublic(goal.nodeId)) {
            "Destination is not open to public navigation: $destinationId"
        }
        val p = start.position
        val exact = index.nodes.values.filter { it.floor == p.floor && it.x == p.x && it.z == p.z }
        if (exact.size > 1) return RouteSearchResult.PositionFailure(RoutePositionError.AMBIGUOUS_NODE)
        val anchored = exact.singleOrNull()
        if (anchored != null && !index.isPublic(anchored.id))
            return RouteSearchResult.PositionFailure(RoutePositionError.NO_SAFE_MATCH)
        val eligible = index.nodes.values.filter { index.isPublic(it.id) }
        val useAccess = anchored == null && geometry?.reviewed == true
        val access = if (useAccess) geometry.approach(p, eligible) else null
        val direct = if (useAccess) access?.node else if (anchored == null) geometry?.match(p,eligible,graph.siteAccess?.excludedEdges.orEmpty()) else null
        if (anchored != null && geometry != null && !geometry.clear(anchored,anchored))
            return RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA)
        if (anchored == null && geometry != null && !geometry.validPosition(p))
            return RouteSearchResult.PositionFailure(RoutePositionError.INVALID_AREA)
        val door = if (!useAccess && anchored == null && direct == null)
            geometry?.matchRoomDoor(p,eligible,graph.siteAccess?.excludedEdges.orEmpty()) else null
        val source = anchored ?: direct ?: door
            ?: return RouteSearchResult.PositionFailure(RoutePositionError.NO_SAFE_MATCH)
        val matchKind = when {
            anchored != null -> RouteMatchKind.EXACT
            direct != null -> RouteMatchKind.DIRECT
            else -> RouteMatchKind.ROOM_DOOR
        }
        // A room-door match is a snap, not proof of a traversable straight line from the sensor point.
        val route = index.search(graph, source.id, goal.nodeId, mode) ?: return RouteSearchResult.NoRoute
        check(RouteValidator.isValid(graph,route,source.id,goal.nodeId,mode)) { "Invalid reconstructed Route" }
        return RouteSearchResult.Success(route,matchKind,access)
    }
}

internal fun validateRouteGraph(graph:RouteGraph) { GraphIndex(graph) }

private class GraphIndex(private val graph: RouteGraph, geometry: RouteGeometry? = null) {
    val nodes = graph.nodes.associateBy { it.id }
    fun isPublic(id: String): Boolean =
        nodes.getValue(id).publicNavigation && id !in graph.siteAccess?.blockedNodeIds.orEmpty()
    private data class Arc(val to: String, val weight: Double, val kind: String)
    private val adjacency = nodes.keys.associateWith { mutableListOf<Arc>() }
    private var heuristicScale = 1.0

    init {
        require(graph.buildingId.isNotBlank() && graph.mapVersion.isNotBlank() && graph.coordinateSystemId.isNotBlank())
        require(nodes.isNotEmpty() && nodes.size == graph.nodes.size) { "Empty graph or duplicate node ID" }
        require(graph.siteAccess == null || graph.siteAccess.profile == "conservative_public") {
            "Unsupported site access profile"
        }
        require(graph.siteAccess?.blockedNodeIds.orEmpty().all { it in nodes }) { "Unknown blocked node" }
        for (n in nodes.values) {
            require(n.id.isNotBlank() && n.x.isFinite() && n.z.isFinite() && n.floor != 0 && n.type in nodeTypes) {
                "Invalid node: ${n.id}"
            }
        }
        val seen = mutableSetOf<Pair<String, String>>()
        val excluded = graph.siteAccess?.excludedEdges.orEmpty().map { e ->
            val a = requireNotNull(nodes[e.a]) { "Unknown excluded edge endpoint: ${e.a}" }
            val b = requireNotNull(nodes[e.b]) { "Unknown excluded edge endpoint: ${e.b}" }
            require(a.floor == b.floor && e.a != e.b) { "Invalid excluded edge: $e" }
            if (e.a < e.b) e.a to e.b else e.b to e.a
        }
        require(excluded.size == excluded.toSet().size) { "Duplicate excluded edge" }
        for (e in graph.edges) {
            val a = requireNotNull(nodes[e.a]) { "Unknown edge endpoint: ${e.a}" }
            val b = requireNotNull(nodes[e.b]) { "Unknown edge endpoint: ${e.b}" }
            val key = if (e.a < e.b) e.a to e.b else e.b to e.a
            require(e.a != e.b && seen.add(key) && e.w.isFinite() && e.w > 0 && e.kind in kinds &&
                (a.floor == b.floor || e.kind != "walk")) { "Invalid edge: $e" }
            require(key !in excluded) { "Excluded edge is active: $e" }
            val d = distance(a, b)
            // Allow only floating-point roundoff, not a materially underweighted edge.
            require(d.isFinite() && (e.w >= d || d - e.w <= 8 * Math.ulp(d))) { "Edge weight below XZ distance: $e" }
            if (d > 0 && e.w < d) heuristicScale = minOf(heuristicScale, Math.nextDown(e.w / d))
            // Exclude known wall-crossing edges before search, so a safe alternative can still win.
            if (!isPublic(a.id) || !isPublic(b.id)) continue
            if (geometry != null && a.floor == b.floor && !geometry.clear(a,b)) continue
            if (geometry != null && (!geometry.clear(a,a) || !geometry.clear(b,b))) continue
            adjacency.getValue(e.a).add(Arc(e.b, e.w, e.kind))
            adjacency.getValue(e.b).add(Arc(e.a, e.w, e.kind))
        }
    }

    private data class Entry(val id: String, val g: Double, val f: Double)
    private data class Parent(val from: String, val kind: String)

    fun search(graph: RouteGraph, source: String, goal: String, mode: String): Route? {
        fun h(id: String): Double {
            val value = heuristicScale * distance(nodes.getValue(id), nodes.getValue(goal))
            require(value.isFinite()) { "Heuristic overflow" }
            return value
        }
        val best = mutableMapOf(source to 0.0)
        val parent = mutableMapOf<String, Parent>()
        val open = PriorityQueue(compareBy<Entry> { it.f }.thenBy { it.id })
        open.add(Entry(source, 0.0, h(source)))
        while (open.isNotEmpty()) {
            val current = open.remove()
            if (current.g != best[current.id]) continue // Ignore stale queue entries.
            if (current.id == goal) {
                val reversed = mutableListOf(nodes.getValue(goal))
                val transitions = mutableListOf<RouteTransition>()
                var id = goal
                while (id != source) {
                    val p = parent.getValue(id)
                    val from = nodes.getValue(p.from)
                    if (from.floor != nodes.getValue(id).floor) transitions.add(RouteTransition(p.from, id, p.kind))
                    reversed.add(from)
                    id = p.from
                }
                val path = reversed.asReversed().toList()
                return Route(graph.buildingId, graph.mapVersion, graph.coordinateSystemId, mode, path,
                    current.g, path.map { it.floor }.distinct(), transitions.asReversed().toList())
            }
            for (arc in adjacency.getValue(current.id)) {
                if (!permits(mode, arc.kind)) continue
                val tentative = current.g + arc.weight
                require(tentative.isFinite()) { "Path cost overflow" }
                if (tentative >= (best[arc.to] ?: Double.POSITIVE_INFINITY)) continue
                val f = tentative + h(arc.to)
                require(f.isFinite()) { "Priority overflow" }
                best[arc.to] = tentative
                parent[arc.to] = Parent(current.id, arc.kind)
                open.add(Entry(arc.to, tentative, f))
            }
        }
        return null
    }
}
