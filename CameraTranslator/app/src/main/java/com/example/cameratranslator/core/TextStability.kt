package com.example.cameratranslator.core

import kotlin.math.max
import kotlin.math.min

/**
 * Whether two OCR readings are most likely the same text seen twice. Digits must match
 * exactly: a changed price or time is new content, not recognition noise.
 */
internal fun isSameReading(a: String, b: String): Boolean {
    val x = a.filterNot { it.isWhitespace() }.take(MAX_COMPARED)
    val y = b.filterNot { it.isWhitespace() }.take(MAX_COMPARED)
    if (x == y) return true
    if (x.filter { it.isDigit() } != y.filter { it.isDigit() }) return false
    val longest = max(x.length, y.length)
    return editDistance(x, y) <= longest * MAX_DIFFERENCE
}

private const val MAX_COMPARED = 200
private const val MAX_DIFFERENCE = 0.15

private fun editDistance(a: String, b: String): Int {
    var previous = IntArray(b.length + 1) { it }
    var current = IntArray(b.length + 1)
    for (i in 1..a.length) {
        current[0] = i
        for (j in 1..b.length) {
            val substitution = previous[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1
            current[j] = min(substitution, min(previous[j], current[j - 1]) + 1)
        }
        val swap = previous
        previous = current
        current = swap
    }
    return previous[b.length]
}
