package com.example.data.util

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File

data class CompressedPhotoResult(
    val uploadBytes: ByteArray,
    val thumbnailBase64: String,
    val width: Int,
    val height: Int
)

object ImageCompressionHelper {

    fun createCameraPhotoUri(context: Context): Uri {
        val photoDir = File(context.cacheDir, "photos").apply { mkdirs() }
        val file = File(photoDir, "survey_${System.currentTimeMillis()}.jpg")
        return androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
    }

    fun compressFromUri(context: Context, uri: Uri): CompressedPhotoResult? {
        return try {
            val boundsOptions = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }

            val sampleSize = calculateInSampleSize(boundsOptions.outWidth, boundsOptions.outHeight, 1024, 1024)
            val decodeOptions = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            val decoded = context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return null

            val scaledForUpload = scaleBitmap(decoded, maxDimension = 1024)
            val uploadOut = ByteArrayOutputStream()
            scaledForUpload.compress(Bitmap.CompressFormat.JPEG, 78, uploadOut)
            val uploadBytes = uploadOut.toByteArray()

            val scaledForThumb = scaleBitmap(decoded, maxDimension = 480)
            var quality = 70
            var thumbBytes: ByteArray
            do {
                val thumbOut = ByteArrayOutputStream()
                scaledForThumb.compress(Bitmap.CompressFormat.JPEG, quality, thumbOut)
                thumbBytes = thumbOut.toByteArray()
                quality -= 10
            } while (thumbBytes.size > 150_000 && quality >= 30)

            val thumbBase64 = Base64.encodeToString(thumbBytes, Base64.NO_WRAP)

            if (scaledForUpload !== decoded) scaledForUpload.recycle()
            if (scaledForThumb !== decoded) scaledForThumb.recycle()
            decoded.recycle()

            CompressedPhotoResult(
                uploadBytes = uploadBytes,
                thumbnailBase64 = thumbBase64,
                width = scaledForUpload.width,
                height = scaledForUpload.height
            )
        } catch (_: Exception) {
            null
        }
    }

    fun decodeBase64ToBitmap(base64: String): Bitmap? {
        if (base64.isBlank()) return null
        return try {
            val bytes = Base64.decode(base64, Base64.DEFAULT)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } catch (_: Exception) {
            null
        }
    }

    private fun scaleBitmap(src: Bitmap, maxDimension: Int): Bitmap {
        val width = src.width
        val height = src.height
        if (width <= maxDimension && height <= maxDimension) return src
        val ratio = minOf(maxDimension.toFloat() / width, maxDimension.toFloat() / height)
        val newW = (width * ratio).toInt().coerceAtLeast(1)
        val newH = (height * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(src, newW, newH, true)
    }

    private fun calculateInSampleSize(width: Int, height: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}
