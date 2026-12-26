package com.example.cameratranslator.translation

import android.content.Context
import android.os.SystemClock
import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

class MLKitTranslationProvider(context: Context) : TranslationProvider {
    private class Model(val translator: Translator) {
        var download: Task<Void>? = null
        @Volatile var failedAt = 0L
    }

    private val assets = context.applicationContext.assets
    private val traditional = TraditionalChineseConverter { assets.open("opencc/$it") }
    private val models = ConcurrentHashMap<String, Model>()

    override suspend fun prepare(sourceLanguage: String, targetLanguage: String, timeoutMs: Long): ModelState {
        val model = model(sourceLanguage, targetLanguage) ?: return ModelState.UNSUPPORTED
        val task = synchronized(model) {
            val current = model.download
            when {
                current == null -> startDownload(model)
                current.isComplete && !current.isSuccessful -> {
                    // Do not restart a failing download on every camera frame.
                    if (SystemClock.elapsedRealtime() - model.failedAt < RETRY_DELAY_MS) return ModelState.FAILED
                    startDownload(model)
                }
                else -> current
            }
        }
        if (task.isComplete && task.isSuccessful) return ModelState.READY
        return try {
            // Cancelling await() only stops waiting; the download itself continues.
            withTimeoutOrNull(timeoutMs) {
                task.await()
                ModelState.READY
            } ?: ModelState.DOWNLOADING
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ModelState.FAILED
        }
    }

    private fun startDownload(model: Model): Task<Void> =
        model.translator.downloadModelIfNeeded(DownloadConditions.Builder().build()).also { task ->
            model.failedAt = SystemClock.elapsedRealtime()
            task.addOnFailureListener { model.failedAt = SystemClock.elapsedRealtime() }
            model.download = task
        }

    override suspend fun translate(text: String, sourceLanguage: String, targetLanguage: String): String? {
        if (text.isBlank()) return null
        val model = model(sourceLanguage, targetLanguage) ?: return null
        return try {
            val translated = model.translator.translate(text).await().takeIf { it.isNotBlank() } ?: return null
            if (code(targetLanguage) == TranslateLanguage.CHINESE) traditional.convert(translated) else translated
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
    }

    private fun model(sourceLanguage: String, targetLanguage: String): Model? {
        val source = code(sourceLanguage) ?: return null
        val target = code(targetLanguage) ?: return null
        if (source == target) return null
        val key = "$source:$target"
        return models[key] ?: synchronized(models) {
            models.getOrPut(key) {
                Model(Translation.getClient(TranslatorOptions.Builder()
                    .setSourceLanguage(source).setTargetLanguage(target).build()))
            }
        }
    }

    private fun code(lang: String): String? = when (lang.lowercase()) {
        "en", "english" -> TranslateLanguage.ENGLISH
        "ja", "japanese" -> TranslateLanguage.JAPANESE
        "zh", "zh-tw", "chinese" -> TranslateLanguage.CHINESE
        else -> null
    }

    private companion object {
        const val RETRY_DELAY_MS = 5_000L
    }
}
