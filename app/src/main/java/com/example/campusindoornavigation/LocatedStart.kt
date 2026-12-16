package com.example.campusindoornavigation

import com.example.campusindoornavigation.routing.RouteGraph
import com.example.campusindoornavigation.routing.RouteJson
import com.example.campusindoornavigation.routing.RoutePositionError
import com.example.campusindoornavigation.routing.RouteStart
import com.example.fingerprintlocalization.Position

// Turns a Localization result into the start for findRouteDetailed(), in the main app only
// (nothing here depends on app/src/debug).
internal object LocatedStart {
    fun toRouteStart(position: Position, graph: RouteGraph): RouteStart {
        val start = RouteJson.decodeStart(position.toJson())
        require(
            start.buildingId == graph.buildingId &&
                start.mapVersion == graph.mapVersion &&
                start.coordinateSystemId == graph.coordinateSystemId &&
                start.position.floor == 1 &&
                position.unit == graph.unit
        ) { "Localization result does not fit the building Graph" }
        return start
    }

    fun positionMessage(reason: RoutePositionError): String = when (reason) {
        RoutePositionError.INVALID_AREA ->
            "定位點在牆內或未定義的通行區域，請移動後重新定位。\nThe position is inside a wall or an undefined area. Move and locate again."
        RoutePositionError.AMBIGUOUS_NODE ->
            "定位點對應多個路網節點，請重新定位。\nThe position matches several nodes. Locate again."
        RoutePositionError.NO_SAFE_MATCH ->
            "附近找不到安全的路網起點，請走到走廊後重新定位。\nNo safe start point nearby. Move to a corridor and locate again."
    }
}
