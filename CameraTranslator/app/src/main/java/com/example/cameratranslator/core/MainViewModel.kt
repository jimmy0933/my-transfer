package com.example.cameratranslator.core

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.camera.core.CameraControl
import androidx.camera.core.ImageProxy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.cameratranslator.core.models.TextElement
import com.example.cameratranslator.history.HistoryDao
import com.example.cameratranslator.history.TranslationHistory
import com.example.cameratranslator.ocr.MLKitOcrProvider
import com.example.cameratranslator.ocr.OcrProvider
import com.example.cameratranslator.translation.MLKitTranslationProvider
import com.example.cameratranslator.translation.TranslationProvider
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    application: Application,
    private val historyDao: HistoryDao
) : AndroidViewModel(application) {
    private val ocrProvider: OcrProvider = MLKitOcrProvider()
    private val translationProvider: TranslationProvider = MLKitTranslationProvider()

    private val _textElements = MutableStateFlow<List<TextElement>>(emptyList())
    val textElements: StateFlow<List<TextElement>> = _textElements.asStateFlow()
    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    // Photo results are kept apart from the live camera results so neither overwrites the other.
    private val _photo = MutableStateFlow(PhotoState())
    val photo: StateFlow<PhotoState> = _photo.asStateFlow()
    private var photoJob: Job? = null

    private val translationCache = ConcurrentHashMap<String, String>()
    private val processing = AtomicBoolean(false)
    private var lastSuccessfulRecognition = 0L
    private val preferences = application.getSharedPreferences("translator_settings", 0)
    var overlayOpacity by mutableFloatStateOf(preferences.getFloat("overlay_opacity", 0.88f))
        private set

    fun saveOverlayOpacity(value: Float) {
        overlayOpacity = value.coerceIn(0.35f, 1f)
        preferences.edit().putFloat("overlay_opacity", overlayOpacity).apply()
    }

    private val _isPaused = MutableStateFlow(false)
    val isPaused: StateFlow<Boolean> = _isPaused.asStateFlow()

    fun togglePaused() {
        _isPaused.value = !_isPaused.value
    }

    var showOriginal = false
    var cameraControl: CameraControl? = null
    var isFlashlightOn = false

    fun toggleFlashlight() {
        isFlashlightOn = !isFlashlightOn
        cameraControl?.enableTorch(isFlashlightOn)
    }

    /** Unbinding the camera also turns the torch off. */
    fun onCameraReleased() {
        cameraControl = null
        isFlashlightOn = false
    }

    fun processImage(imageProxy: ImageProxy) {
        if (_isPaused.value || !processing.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }
        viewModelScope.launch(Dispatchers.Default) {
            try {
                val detected = ocrProvider.recognizeText(imageProxy, imageProxy.imageInfo.rotationDegrees)
                translateAndPublish(detected)
            } catch (_: Exception) {
                _statusMessage.value = "辨識失敗，請重新對焦"
            } finally {
                imageProxy.close()
                processing.set(false)
            }
        }
    }

    private suspend fun translateAndPublish(detected: List<TextElement>) {
        // Paused while this frame was in flight: keep what the user froze on screen.
        if (_isPaused.value) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (detected.isEmpty()) {
            if (now - lastSuccessfulRecognition > 1800L) _textElements.value = emptyList()
            _statusMessage.value = "請對準清楚的英文或日文文字"
            return
        }
        lastSuccessfulRecognition = now
        _statusMessage.value = "正在辨識及準備離線翻譯模型…"
        val current = _textElements.value
        val translated = translateAll(detected, current)
        if (_isPaused.value) return
        if (translated.any { it.translatedText != null }) {
            _textElements.value = translated
            _statusMessage.value = null
        } else {
            // Never render a tiny black box containing invisible/empty "translated" text.
            _statusMessage.value = "尚未完成翻譯：請連線下載語言模型後再試"
        }
    }

    private suspend fun translateAll(
        detected: List<TextElement>,
        current: List<TextElement> = emptyList()
    ): List<TextElement> =
        detected.map { element ->
            val original = element.originalText
            val key = element.sourceLanguage + ":" + original
            val old = current.firstOrNull {
                it.originalText == original && it.sourceLanguage == element.sourceLanguage
            }?.translatedText
            val value = translationCache[key] ?: old ?: translationProvider.translate(
                original, element.sourceLanguage, "zh"
            )
            if (!value.isNullOrBlank()) translationCache[key] = value
            element.copy(translatedText = value)
        }

    fun translatePhoto(uri: Uri) {
        photoJob?.cancel()
        _photo.value = PhotoState(status = "正在載入圖片…")
        // State is only written on the main thread, so a cancelled job can never
        // publish over the photo that replaced it.
        photoJob = viewModelScope.launch {
            var bitmap: Bitmap? = null
            try {
                val loaded = withContext(Dispatchers.IO) {
                    decodePhoto(getApplication<Application>().contentResolver, uri)
                }
                bitmap = loaded
                _photo.value = PhotoState(loaded, status = "正在辨識及準備離線翻譯模型…")
                val translated = withContext(Dispatchers.Default) {
                    translateAll(ocrProvider.recognizeTextFromBitmap(loaded))
                }
                ensureActive()
                val status = when {
                    translated.isEmpty() -> "圖片中找不到英文或日文文字"
                    translated.none { it.translatedText != null } -> "尚未完成翻譯：請連線下載語言模型後再試"
                    else -> null
                }
                _photo.value = PhotoState(loaded, translated, status)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _photo.value = PhotoState(bitmap, status = if (bitmap == null) "無法讀取圖片" else "圖片辨識失敗")
            }
        }
    }

    fun clearPhoto() {
        photoJob?.cancel()
        _photo.value = PhotoState()
    }

    fun saveToHistory(element: TextElement) {
        viewModelScope.launch {
            historyDao.insertHistory(
                TranslationHistory(
                    sourceLanguage = element.sourceLanguage,
                    originalText = element.originalText,
                    translatedText = element.translatedText ?: ""
                )
            )
        }
    }
}
