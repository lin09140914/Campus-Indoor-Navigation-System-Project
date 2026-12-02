package com.example.sensorteam

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PositionProviderTest {
    @Test
    fun returnsPresetPositionsWithinSvgBoundsWithoutRepeatingConsecutively() {
        val presets = setOf(
            SvgPosition(90.0, 202.5),
            SvgPosition(507.5, 202.5),
            SvgPosition(882.5, 202.5),
        )
        val provider = PositionProvider()
        var previous: SvgPosition? = null

        repeat(100) {
            val position = provider.getCurrentPosition()
            assertTrue(position in presets)
            assertTrue(position.u in 0.0..1122.6667)
            assertTrue(position.v in 0.0..793.62665)
            assertNotEquals(previous, position)
            previous = position
        }
    }
}
