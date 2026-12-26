package com.example.cameratranslator.camera

import android.content.Context
import android.util.Log
import android.util.Size
import android.view.ScaleGestureDetector
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.example.cameratranslator.core.MainViewModel

// CameraX analyzes 640x480 by default, which is too coarse for small text.
private val ANALYSIS_SIZE = Size(1920, 1080)

@Composable
fun CameraPreviewScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val previewView = remember { PreviewView(context) }
    val binding = remember { CameraBinding() }

    // The camera is bound to the Activity, so it must be released explicitly when
    // this screen goes away; otherwise it keeps running behind the other screens.
    DisposableEffect(Unit) {
        onDispose {
            binding.release()
            viewModel.onCameraReleased()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = { offset ->
                        val factory = previewView.meteringPointFactory
                        val point = factory.createPoint(offset.x, offset.y)
                        val action = FocusMeteringAction.Builder(point).build()
                        try {
                            val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                            val cameraProvider = cameraProviderFuture.get()
                            // Just tapping logic is handled inside preview touch listener
                        } catch (e: Exception) {
                            Log.e("CameraPreview", "Focus failed", e)
                        }
                    }
                )
            }
    ) {
        AndroidView(
            factory = {
                val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
                cameraProviderFuture.addListener({
                    if (binding.released) return@addListener
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder()
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                                .build()
                        )
                        .build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }

                    val imageAnalyzer = ImageAnalysis.Builder()
                        .setResolutionSelector(
                            ResolutionSelector.Builder()
                                .setAspectRatioStrategy(AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY)
                                .setResolutionStrategy(
                                    ResolutionStrategy(
                                        ANALYSIS_SIZE,
                                        ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER
                                    )
                                )
                                .build()
                        )
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also {
                            it.setAnalyzer(ContextCompat.getMainExecutor(context)) { imageProxy ->
                                viewModel.processImage(imageProxy)
                            }
                        }

                    try {
                        cameraProvider.unbindAll()
                        binding.unbind = {
                            imageAnalyzer.clearAnalyzer()
                            cameraProvider.unbind(preview, imageAnalyzer)
                        }
                        // Share a ViewPort so ImageAnalysis cropRect matches visible PreviewView.
                        val group = UseCaseGroup.Builder()
                            .addUseCase(preview)
                            .addUseCase(imageAnalyzer)
                        previewView.viewPort?.let { group.setViewPort(it) }
                        val camera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            group.build()
                        )

                        viewModel.cameraControl = camera.cameraControl

                        // Setup zoom and tap to focus via PreviewView
                        val listener = object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                            override fun onScale(detector: ScaleGestureDetector): Boolean {
                                val currentZoomRatio = camera.cameraInfo.zoomState.value?.zoomRatio ?: 1f
                                val delta = detector.scaleFactor
                                camera.cameraControl.setZoomRatio(currentZoomRatio * delta)
                                return true
                            }
                        }
                        val scaleGestureDetector = ScaleGestureDetector(context, listener)
                        previewView.setOnTouchListener { _, event ->
                            scaleGestureDetector.onTouchEvent(event)
                            if (event.action == android.view.MotionEvent.ACTION_DOWN) {
                                val factory = previewView.meteringPointFactory
                                val point = factory.createPoint(event.x, event.y)
                                val action = FocusMeteringAction.Builder(point).build()
                                camera.cameraControl.startFocusAndMetering(action)
                            }
                            true
                        }

                    } catch (exc: Exception) {
                        // Handle errors
                    }
                }, ContextCompat.getMainExecutor(context))
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

/** Tracks what one CameraPreviewScreen bound; only touched on the main thread. */
private class CameraBinding {
    var released = false
        private set
    var unbind: (() -> Unit)? = null

    fun release() {
        released = true
        unbind?.invoke()
        unbind = null
    }
}
