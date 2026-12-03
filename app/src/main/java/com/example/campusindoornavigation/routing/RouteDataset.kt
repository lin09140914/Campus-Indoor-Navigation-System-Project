package com.example.campusindoornavigation.routing

/** Join independently supplied floor graphs, without guessing cross-floor connections. */
data class RouteDataset(val graph:RouteGraph,val destinations:RouteDestinations) {
    companion object {
        fun merge(parts:List<RouteDataset>, verifiedCrossFloorEdges:List<RouteEdge> = emptyList()):RouteDataset {
            require(parts.isNotEmpty())
            val first=parts.first().graph
            val floors=mutableSetOf<Int>(); val nodes=mutableMapOf<String,RouteNode>()
            val edges=mutableListOf<RouteEdge>(); val places=mutableListOf<RouteLocation>()
            for ((g,d) in parts) {
                require(g.buildingId==first.buildingId && g.mapVersion==first.mapVersion && g.coordinateSystemId==first.coordinateSystemId && g.unit==first.unit && g.status==first.status) { "Incompatible floor graphs" }
                require(d.buildingId==g.buildingId && d.mapVersion==g.mapVersion) { "Incompatible floor destinations" }
                val floorIds=g.nodes.map { it.floor }.distinct(); require(floorIds.size==1) { "Expected one floor per input graph" }
                val floor=floorIds.single(); require(floors.add(floor)) { "Duplicate floor" }
                val ids=g.nodes.map { it.id }.toSet()
                for(n in g.nodes) require(nodes.put(n.id,n)==null) { "Duplicate node: ${n.id}" }
                require(g.edges.all { it.a in ids && it.b in ids }) { "Floor graph references external node" }
                require(d.locations.all { it.floor==floor && it.nodeId in ids }) { "Invalid floor destination" }
                edges.addAll(g.edges); places.addAll(d.locations)
            }
            require(places.map { it.id }.distinct().size==places.size) { "Duplicate destination ID" }
            for(e in verifiedCrossFloorEdges) {
                val a=requireNotNull(nodes[e.a]); val b=requireNotNull(nodes[e.b])
                require(a.floor!=b.floor && e.kind in setOf("stair","elev") && a.type==e.kind && b.type==e.kind) { "Invalid cross-floor facility edge" }
                edges.add(e)
            }
            val graph=first.copy(nodes=nodes.values.toList(),edges=edges)
            // Reuse the same GraphIndex validations, including edge weight and duplicate edges.
            validateRouteGraph(graph)
            return RouteDataset(graph,RouteDestinations(first.buildingId,first.mapVersion,places))
        }
    }
}
