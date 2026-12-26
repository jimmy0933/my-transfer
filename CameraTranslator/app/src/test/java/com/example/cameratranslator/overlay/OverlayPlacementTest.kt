package com.example.cameratranslator.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OverlayPlacementTest {
    private fun place(left: Float, width: Float, screen: Float = 400f) =
        placeHorizontally(left, width, screen, minWidth = 136f, maxWidth = 300f, margin = 8f)

    @Test
    fun keepsPositionWhenItFits() = assertEquals(50f to 200f, place(50f, 200f))

    @Test
    fun shiftsLeftAtTheRightEdge() = assertEquals(256f to 136f, place(390f, 20f))

    @Test
    fun neverLeavesTheScreen() {
        listOf(100f, 136f, 400f, 1000f).forEach { screen ->
            listOf(-50f, 0f, 300f, 2000f).forEach { left ->
                val (x, width) = place(left, 500f, screen)
                assertTrue(x >= 0f && x + width <= screen)
            }
        }
    }
}
