package com.example.cameratranslator.translation

enum class ModelState { READY, DOWNLOADING, FAILED, UNSUPPORTED }

interface TranslationProvider {
    /**
     * Starts downloading the language pair if needed and waits at most [timeoutMs] for it.
     * The download carries on in the background after a timeout.
     */
    suspend fun prepare(sourceLanguage: String, targetLanguage: String, timeoutMs: Long): ModelState

    /** Requires a READY pair. A null result means translation failed; never present the source as a translation. */
    suspend fun translate(text: String, sourceLanguage: String, targetLanguage: String): String?
}
