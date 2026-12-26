package com.example.cameratranslator.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextStabilityTest {
    @Test
    fun toleratesOcrNoise() {
        assertTrue(isSameReading("Please keep the door closed", "Please keep the d0or closed".replace('0', 'o')))
        assertTrue(isSameReading("Please keep the door closed", "Plcase keep the door closed"))
        assertTrue(isSameReading("Emergency\nexit", "Emergency exit"))
    }

    @Test
    fun differentTextIsNew() {
        assertFalse(isSameReading("Entrance", "Emergency exit"))
        assertFalse(isSameReading("PUSH", "PULL"))
    }

    @Test
    fun changedDigitsAreNewContent() {
        assertFalse(isSameReading("The last train leaves at 10:30", "The last train leaves at 10:50"))
    }
}
