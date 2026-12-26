package com.example.cameratranslator.core

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Rect
import android.net.Uri
import android.os.SystemClock
import android.util.LruCache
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
import com.example.cameratranslator.translation.ModelState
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
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject

private const val TARGET = "zh"
private const val STALE_OVERLAY_MS = 1_800L
private const val CAMERA_MODEL_WAIT_MS = 300L
private const val PHOTO_MODEL_WAIT_MS = 90_000L

enum class TorchStatus { UNAVAILABLE, OFF, ON }

@HiltViewModel
class MainViewModel @Inject constructor(
    application: Application,
    private val historyDao: HistoryDao
) : AndroidViewModel(application) {
    private val ocrProvider: OcrProvider = MLKitOcrProvider()
    private val translationProvider: TranslationProvider = MLKitTranslationProvider(application)

    private val _textElements = MutableStateFlow<List<TextElement>>(emptyList())
    val textElements: StateFlow<List<TextElement>> = _textElements.asStateFlow()
    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    // Photo results are kept apart from the live camera results so neither overwrites the other.
    private val _photo = MutableStateFlow(PhotoState())
    val photo: StateFlow<PhotoState> = _photo.asStateFlow()
    private var photoJob: Job? = null

    private val translationCache = LruCache<String, String>(500)
    private val processing = AtomicBoolean(false)
    // Only touched by the frame that holds [processing].
    private var previousFrame: List<TextElement> = emptyList()
    private var lastTranslationShown = 0L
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

    private var cameraControl: CameraControl? = null
    private val _torch = MutableStateFlow(TorchStatus.UNAVAILABLE)
    val torch: StateFlow<TorchStatus> = _torch.asStateFlow()

    fun toggleFlashlight() {
        cameraControl?.enableTorch(_torch.value != TorchStatus.ON)
    }

    fun onTorchChanged(on: Boolean) {
        _torch.value = if (on) TorchStatus.ON else TorchStatus.OFF
    }

    fun onCameraReady(control: CameraControl) {
        cameraControl = control
        _statusMessage.value = null
    }

    fun onCameraError() {
        _statusMessage.value = "無法啟動相機，請確認沒有其他 App 正在使用"
    }

    fun onCameraReleased() {
        cameraControl = null
        _torch.value = TorchStatus.UNAVAILABLE
    }

    fun processImage(imageProxy: ImageProxy) {
        if (_isPaused.value || !processing.compareAndSet(false, true)) {
            imageProxy.close()
            return
        }
        viewModelScope.launch(Dispatchers.Default) {
            try {
                // Release the frame right after OCR; translation does not need it.
                val detected = imageProxy.use {
                    ocrProvider.recognizeText(it, it.imageInfo.rotationDegrees)
                }
                publishFrame(detected)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                _statusMessage.value = "辨識失敗，請重新對焦"
            } finally {
                processing.set(false)
            }
        }
    }

    private suspend fun publishFrame(detected: List<TextElement>) {
        // Paused while this frame was in flight: keep what the user froze on screen.
        if (_isPaused.value) return
        val previous = previousFrame
        previousFrame = detected
        if (detected.isEmpty()) {
            clearStaleOverlay()
            _statusMessage.value = "請對準清楚的英文或日文文字"
            return
        }

        val shown = _textElements.value
        var problem: String? = null
        val states = HashMap<String, ModelState>()
        val translated = detected.map { element ->
            translationCache.get(cacheKey(element))?.let { return@map element.copy(translatedText = it) }
            val sameLanguage = { other: TextElement -> other.sourceLanguage == element.sourceLanguage }
            val readTwice = previous.any { sameLanguage(it) && it.originalText == element.originalText }
            if (!readTwice) {
                // OCR noise in text that is already translated: keep the translation on screen.
                shown.firstOrNull {
                    it.translatedText != null && sameLanguage(it) && overlaps(it, element) &&
                        isSameReading(it.originalText, element.originalText)
                }?.let {
                    return@map element.copy(originalText = it.originalText, translatedText = it.translatedText)
                }
                // Not steady yet, e.g. while panning: wait for the next frame.
                val steady = previous.any {
                    sameLanguage(it) && overlaps(it, element) && isSameReading(it.originalText, element.originalText)
                }
                if (!steady) return@map element
            }
            val state = states.getOrPut(element.sourceLanguage) {
                translationProvider.prepare(element.sourceLanguage, TARGET, CAMERA_MODEL_WAIT_MS)
            }
            if (state != ModelState.READY) {
                problem = describe(state)
                return@map element
            }
            val value = translate(element)
            if (value == null) problem = "翻譯失敗，請再試一次"
            element.copy(translatedText = value)
        }

        if (_isPaused.value) return
        if (translated.any { it.translatedText != null }) {
            lastTranslationShown = SystemClock.elapsedRealtime()
            _textElements.value = translated
        } else {
            clearStaleOverlay()
        }
        _statusMessage.value = problem
    }

    private fun clearStaleOverlay() {
        if (SystemClock.elapsedRealtime() - lastTranslationShown > STALE_OVERLAY_MS) {
            _textElements.value = emptyList()
        }
    }

    private fun overlaps(a: TextElement, b: TextElement): Boolean {
        val first = a.boundingBox ?: return false
        val second = b.boundingBox ?: return false
        return Rect.intersects(first, second)
    }

    private fun cacheKey(element: TextElement) = element.sourceLanguage + ":" + element.originalText

    private suspend fun translate(element: TextElement): String? {
        val key = cacheKey(element)
        return translationCache.get(key)
            ?: translationProvider.translate(element.originalText, element.sourceLanguage, TARGET)
                ?.also { translationCache.put(key, it) }
    }

    private fun describe(state: ModelState): String? = when (state) {
        ModelState.READY -> null
        ModelState.DOWNLOADING -> "正在下載離線翻譯模型，請保持網路連線…"
        ModelState.FAILED -> "翻譯模型下載失敗，請檢查網路連線"
        ModelState.UNSUPPORTED -> "不支援這個語言"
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
                _photo.value = PhotoState(loaded, status = "正在辨識文字…")
                val detected = withContext(Dispatchers.Default) { ocrProvider.recognizeTextFromBitmap(loaded) }
                ensureActive()
                if (detected.isEmpty()) {
                    _photo.value = PhotoState(loaded, status = "圖片中找不到英文或日文文字")
                    return@launch
                }

                _photo.value = PhotoState(loaded, status = "正在翻譯，首次使用需下載離線翻譯模型…")
                var problem: String? = null
                val states = detected.map { it.sourceLanguage }.distinct().associateWith {
                    translationProvider.prepare(it, TARGET, PHOTO_MODEL_WAIT_MS)
                }
                val translated = withContext(Dispatchers.Default) {
                    detected.map { element ->
                        val state = states.getValue(element.sourceLanguage)
                        val value = if (state == ModelState.READY) translate(element) else null
                        if (value == null) {
                            problem = when (state) {
                                ModelState.READY -> "部分文字翻譯失敗"
                                ModelState.DOWNLOADING -> "翻譯模型仍在下載，請稍後重新選擇圖片"
                                else -> describe(state)
                            }
                        }
                        element.copy(translatedText = value)
                    }
                }
                ensureActive()
                _photo.value = PhotoState(loaded, translated, problem)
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
