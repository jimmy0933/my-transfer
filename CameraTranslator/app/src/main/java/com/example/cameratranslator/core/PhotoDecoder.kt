package com.example.cameratranslator.core

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import java.io.IOException
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

// Limits total pixels (about 16 MB as ARGB_8888) rather than just the long side,
// so tall screenshots stay readable for OCR.
private const val MAX_PIXELS = 4_194_304.0
private const val MAX_SIDE = 4096.0

/** Scale (at most 1) that keeps a photo within the memory and texture size limits. */
internal fun photoScale(width: Int, height: Int): Double =
    min(1.0, min(sqrt(MAX_PIXELS / (width.toDouble() * height)), MAX_SIDE / max(width, height)))

/** Decodes a photo already downscaled. Blocking: call from a background thread. */
internal fun decodePhoto(resolver: ContentResolver, uri: Uri): Bitmap {
    if (Build.VERSION.SDK_INT >= 28) {
        return ImageDecoder.decodeBitmap(ImageDecoder.createSource(resolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val scale = photoScale(info.size.width, info.size.height)
            if (scale < 1.0) {
                decoder.setTargetSize(
                    (info.size.width * scale).roundToInt().coerceAtLeast(1),
                    (info.size.height * scale).roundToInt().coerceAtLeast(1)
                )
            }
        }
    }

    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    if (options.outWidth <= 0 || options.outHeight <= 0) throw IOException("Cannot read image")
    val scale = photoScale(options.outWidth, options.outHeight)
    var sample = 1
    while (1.0 / sample > scale) sample *= 2
    options.inJustDecodeBounds = false
    options.inSampleSize = sample
    val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        ?: throw IOException("Cannot decode image")

    // Unlike ImageDecoder, BitmapFactory ignores the rotation stored by the camera.
    val degrees = try {
        resolver.openInputStream(uri)?.use { ExifInterface(it).rotationDegrees } ?: 0
    } catch (_: IOException) {
        0
    }
    if (degrees == 0) return bitmap
    val matrix = Matrix().apply { postRotate(degrees.toFloat()) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}
