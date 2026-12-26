package com.example.cameratranslator.overlay

/** Horizontal placement of a translation box, all in pixels: (left, width). */
internal fun placeHorizontally(
    rawLeft: Float,
    wantedWidth: Float,
    screenWidth: Float,
    minWidth: Float,
    maxWidth: Float,
    margin: Float
): Pair<Float, Float> {
    val available = (screenWidth - 2 * margin).coerceAtLeast(0f)
    val width = wantedWidth.coerceIn(minWidth, maxWidth).coerceAtMost(available)
    // Shift left rather than letting the box run off the right edge.
    val left = rawLeft.coerceIn(0f, (screenWidth - margin - width).coerceAtLeast(0f))
    return left to width
}
