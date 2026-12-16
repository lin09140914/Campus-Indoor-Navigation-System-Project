package com.example.campusindoornavigation.routing

import java.io.File

internal fun readFixture(file: File): Pair<RouteGraph, RouteDestinations> {
    val rows = file.readLines().map { it.split('\t') }.groupBy { it.first() }
    val g = rows.getValue("G").single()
    val d = rows.getValue("C").single()
    fun edges(key: String) = rows[key].orEmpty().map {
        RouteEdge(it[1], it[2], it[3].toDouble(), it[4])
    }
    val access = RouteSiteAccess(g[6], edges("X"), rows["B"].orEmpty().map { it[1] }.toSet())
    val nodes = rows.getValue("N").map {
        RouteNode(it[1], it[2].toDouble(), it[3].toDouble(), it[4].toInt(), it[5], it[6].toBooleanStrict())
    }
    val graph = RouteGraph(g[1], g[2], g[3], nodes, edges("E"), g[4], g[5], access)
    val places = RouteDestinations(d[1], d[2], rows.getValue("D").map {
        RouteLocation(it[1], it[2], it[3].toInt(), it[4], it[5], it[6].toBooleanStrict())
    })
    return graph to places
}

internal fun RouteGraph.openIds() = nodes.filter { it.publicNavigation }
    .map { it.id }.toSet() - siteAccess?.blockedNodeIds.orEmpty()
