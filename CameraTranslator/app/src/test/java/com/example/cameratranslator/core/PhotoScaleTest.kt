package com.example.cameratranslator.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoScaleTest {
    @Test
    fun smallPhotoIsNotScaled() {
        assertEquals(1.0, photoScale(1080, 1920), 0.0)
    }

    @Test
    fun largePhotoFitsPixelBudget() {
        val scale = photoScale(8160, 6144) // 50 MP
        assertTrue(8160 * scale * 6144 * scale <= 4_194_305.0)
        assertTrue(scale > 0.25)
    }

    @Test
    fun tallScreenshotKeepsReadableWidth() {
        val scale = photoScale(1080, 8000)
        assertTrue(8000 * scale <= 4096.001)
        assertTrue(1080 * scale > 500)
    }
}
