package com.example.cameratranslator.core

import android.graphics.Bitmap
import com.example.cameratranslator.core.models.TextElement

data class PhotoState(
    val bitmap: Bitmap? = null,
    val textElements: List<TextElement> = emptyList(),
    val status: String? = null
)
