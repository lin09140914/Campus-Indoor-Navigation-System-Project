package com.example.campusindoornavigation.routing

import kotlin.math.abs
import kotlin.math.max

/** Verify the shared Route contract independently of the A* parent reconstruction. */
object RouteValidator {
    fun isValid(graph:RouteGraph,route:Route,sourceId:String,goalId:String,mode:String):Boolean {
        if(mode !in setOf("any","stair","elev") || route.mode!=mode ||
            route.buildingId!=graph.buildingId || route.mapVersion!=graph.mapVersion || route.coordinateSystemId!=graph.coordinateSystemId ||
            route.path.isEmpty() || route.path.first().id!=sourceId || route.path.last().id!=goalId ||
            !route.length.isFinite() || route.length<0 || route.path.map{it.id}.distinct().size!=route.path.size) return false
        val nodes=graph.nodes.associateBy{it.id}
        if(route.path.any{nodes[it.id]!=it || !it.publicNavigation ||
                it.id in graph.siteAccess?.blockedNodeIds.orEmpty()}) return false
        val edges=graph.edges.associateBy{setOf(it.a,it.b)}
        val excluded=graph.siteAccess?.excludedEdges.orEmpty().map { setOf(it.a,it.b) }.toSet()
        val transitions=mutableListOf<RouteTransition>(); var cost=0.0
        for((a,b) in route.path.zipWithNext()) {
            val e=edges[setOf(a.id,b.id)] ?: return false
            if(setOf(a.id,b.id) in excluded) return false
            if(!e.w.isFinite() || e.w<=0 || e.kind !in setOf("walk","stair","elev") ||
                (mode=="stair" && e.kind=="elev") || (mode=="elev" && e.kind=="stair")) return false
            if(a.floor!=b.floor) {
                if(e.kind=="walk") return false
                transitions.add(RouteTransition(a.id,b.id,e.kind))
            }
            cost+=e.w
        }
        return cost.isFinite() && abs(cost-route.length)<=max(1e-10,8*Math.ulp(cost)) &&
            route.floors==route.path.map{it.floor}.distinct() && route.transitions==transitions
    }
}
