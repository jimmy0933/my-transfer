package com.example.cameratranslator.translation

import java.io.InputStream

/**
 * Simplified Chinese -> Traditional Chinese with Taiwan wording. ML Kit only offers one
 * "zh" model, which outputs Simplified. Follows OpenCC's s2twp pipeline and dictionaries:
 * longest-match segmentation, S->T conversion, then Taiwan phrases and variants per segment.
 *
 * Dictionaries load on first use, so call [convert] from a background thread.
 */
class TraditionalChineseConverter(private val open: (String) -> InputStream) {
    private val phrases by lazy { load("STPhrases.txt", "STPhrases_GeneratedFromRegionalPhrases.txt") }
    private val characters by lazy { load("STCharacters.txt") }
    private val taiwan by lazy { load("TWVariants.txt", "TWVariantsPhrases.txt", "TWPhrases.txt") }

    fun convert(text: String): String {
        val result = StringBuilder(text.length)
        val unmatched = StringBuilder()
        fun flush() {
            if (unmatched.isEmpty()) return
            result.append(taiwan.replaceAll(characters.replaceAll(unmatched.toString())))
            unmatched.clear()
        }
        var i = 0
        while (i < text.length) {
            val length = phrases.matchLength(text, i)
            if (length == 0) {
                unmatched.append(text[i++])
            } else {
                flush()
                result.append(taiwan.replaceAll(phrases.entries.getValue(text.substring(i, i + length))))
                i += length
            }
        }
        flush()
        return result.toString()
    }

    /** Later files win when the same key appears twice. */
    private fun load(vararg names: String): Dictionary {
        val entries = HashMap<String, String>()
        names.forEach { name ->
            open(name).bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.forEach { line ->
                    val tab = line.indexOf('\t')
                    // Several candidates are separated by spaces; the first is preferred.
                    if (tab > 0 && line[0] != '#') {
                        entries[line.substring(0, tab)] = line.substring(tab + 1).substringBefore(' ')
                    }
                }
            }
        }
        return Dictionary(entries)
    }

    private class Dictionary(val entries: Map<String, String>) {
        // Longest key per first character keeps the longest-match scan short.
        private val maxLength = HashMap<Char, Int>().also { longest ->
            entries.keys.forEach { key -> longest[key[0]] = maxOf(longest[key[0]] ?: 0, key.length) }
        }

        fun matchLength(text: String, start: Int): Int {
            val longest = minOf(maxLength[text[start]] ?: return 0, text.length - start)
            for (length in longest downTo 1) {
                if (entries.containsKey(text.substring(start, start + length))) return length
            }
            return 0
        }

        fun replaceAll(text: String): String = buildString(text.length) {
            var i = 0
            while (i < text.length) {
                val length = matchLength(text, i)
                if (length == 0) {
                    append(text[i++])
                } else {
                    append(entries.getValue(text.substring(i, i + length)))
                    i += length
                }
            }
        }
    }
}
