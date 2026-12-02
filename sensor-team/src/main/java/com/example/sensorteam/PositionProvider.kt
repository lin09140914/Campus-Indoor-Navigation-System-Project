package com.example.sensorteam

data class SvgPosition(val u: Double, val v: Double)

class PositionProvider {
    // Corridor nodes from data/drafts/floor-1/graph.json in root SVG coordinates.
    private val positions = listOf(
        SvgPosition(90.0, 202.5),
        SvgPosition(507.5, 202.5),
        SvgPosition(882.5, 202.5),
    )
    private var previousPosition: SvgPosition? = null

    @Synchronized
    fun getCurrentPosition(): SvgPosition {
        val position = positions.filter { it != previousPosition }.random()
        previousPosition = position
        return position
    }
}
