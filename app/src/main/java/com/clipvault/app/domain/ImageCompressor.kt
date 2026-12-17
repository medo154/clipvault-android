package com.clipvault.app.domain

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.UUID
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class CompressedImageResult(
    val stagedFile: File,
    val sha256: String
)

object ImageCompressor {

    internal const val MAX_RAW_IMAGE_BYTES = 32L * 1024L * 1024L
    internal const val MAX_INPUT_DIM_PX = 16_384
    internal const val MAX_HEADER_PIXELS = 100_000_000L
    internal const val MAX_DECODE_PIXELS = 16_588_800L
    internal const val MAX_SHORT_EDGE_PX = 1440
    internal const val MAX_OUTPUT_PIXELS = 4_147_200L
    internal const val MAX_WEBP_DIM_PX = 16_383
    internal const val MAX_THUMB_DECODE_PIXELS = 1_048_576L
    private const val WEBP_QUALITY = 80

    suspend fun compressUriToStagedWebp(
        context: Context,
        uri: Uri,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): CompressedImageResult? = withContext(ioDispatcher) {
        val resolver = context.contentResolver
        val stagingDir = File(context.cacheDir, "webp_staging").apply { mkdirs() }
        val tempInput = File(stagingDir, "raw_${UUID.randomUUID()}.tmp")
        val stagedWebp = File(stagingDir, "staged_${UUID.randomUUID()}.webp")

        var decoded: Bitmap? = null
        var oriented: Bitmap? = null
        var scaled: Bitmap? = null

        try {
            val declaredLength = runCatching {
                resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            }.getOrNull()
            if (declaredLength != null && declaredLength != AssetFileDescriptor.UNKNOWN_LENGTH &&
                declaredLength > MAX_RAW_IMAGE_BYTES
            ) {
                return@withContext null
            }

            val copiedOk = resolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempInput).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        total += read
                        if (total > MAX_RAW_IMAGE_BYTES) {
                            return@use false
                        }
                        output.write(buffer, 0, read)
                    }
                    total > 0L
                }
            } ?: false

            if (!copiedOk || !tempInput.exists() || tempInput.length() == 0L) {
                return@withContext null
            }

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tempInput.absolutePath, boundsOpts)
            val w = boundsOpts.outWidth
            val h = boundsOpts.outHeight
            val mime = boundsOpts.outMimeType
            if ((mime != null && !mime.startsWith("image/", ignoreCase = true)) ||
                w <= 0 || h <= 0 ||
                w > MAX_INPUT_DIM_PX || h > MAX_INPUT_DIM_PX ||
                (w.toLong() * h.toLong()) > MAX_HEADER_PIXELS
            ) {
                return@withContext null
            }

            val sampleSize = calculateInSampleSize(
                width = w,
                height = h,
                maxPixels = MAX_DECODE_PIXELS,
                maxSingleDim = MAX_WEBP_DIM_PX
            )
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            decoded = BitmapFactory.decodeFile(tempInput.absolutePath, decodeOpts)
                ?: return@withContext null

            oriented = applyExifOrientation(tempInput, decoded)
            scaled = scaleDownIfNeeded(oriented, MAX_SHORT_EDGE_PX, MAX_OUTPUT_PIXELS, MAX_WEBP_DIM_PX)

            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }

            FileOutputStream(stagedWebp).use { out ->
                val ok = scaled.compress(format, WEBP_QUALITY, out)
                out.flush()
                if (!ok) {
                    stagedWebp.delete()
                    return@withContext null
                }
            }

            val digest = MessageDigest.getInstance("SHA-256")
            stagedWebp.inputStream().use { stream ->
                val buffer = ByteArray(8192)
                var read = stream.read(buffer)
                while (read != -1) {
                    digest.update(buffer, 0, read)
                    read = stream.read(buffer)
                }
            }
            val sha = digest.digest().joinToString("") { "%02x".format(it) }
            CompressedImageResult(stagedFile = stagedWebp, sha256 = sha)
        } catch (t: Throwable) {
            if (t is CancellationException) {
                stagedWebp.delete()
                throw t
            }
            stagedWebp.delete()
            null
        } finally {
            if (scaled != null && scaled !== oriented && scaled !== decoded && !scaled.isRecycled) {
                scaled.recycle()
            }
            if (oriented != null && oriented !== decoded && !oriented.isRecycled) {
                oriented.recycle()
            }
            if (decoded != null && !decoded.isRecycled) {
                decoded.recycle()
            }
            tempInput.delete()
        }
    }

    suspend fun decodeThumbnail(
        path: String,
        maxPx: Int = 420,
        ioDispatcher: CoroutineDispatcher = Dispatchers.IO
    ): Bitmap? = withContext(ioDispatcher) {
        var decoded: Bitmap? = null
        try {
            val file = File(path)
            if (!file.exists()) return@withContext null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            val w = bounds.outWidth
            val h = bounds.outHeight
            if (w <= 0 || h <= 0) return@withContext null

            val opts = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(
                    width = w,
                    height = h,
                    maxPixels = MAX_THUMB_DECODE_PIXELS,
                    maxSingleDim = maxPx * 2
                )
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            decoded = BitmapFactory.decodeFile(path, opts) ?: return@withContext null
            val scaled = scaleThumbnailBox(decoded, maxPx)
            if (scaled !== decoded && !decoded.isRecycled) {
                decoded.recycle()
            }
            scaled
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            if (decoded != null && !decoded.isRecycled) decoded.recycle()
            null
        }
    }

    internal fun calculateInSampleSize(
        width: Int,
        height: Int,
        maxPixels: Long,
        maxSingleDim: Int
    ): Int {
        var inSampleSize = 1
        while (true) {
            val sampledW = (width / inSampleSize).toLong().coerceAtLeast(1L)
            val sampledH = (height / inSampleSize).toLong().coerceAtLeast(1L)
            if ((sampledW * sampledH) <= maxPixels &&
                sampledW <= maxSingleDim &&
                sampledH <= maxSingleDim
            ) {
                break
            }
            inSampleSize *= 2
        }
        return inSampleSize
    }

    internal fun computeScaledDimensions(
        width: Int,
        height: Int,
        maxShortEdge: Int = MAX_SHORT_EDGE_PX,
        maxOutputPixels: Long = MAX_OUTPUT_PIXELS,
        maxSingleEdge: Int = MAX_WEBP_DIM_PX
    ): Pair<Int, Int> {
        val shortEdge = min(width, height).toDouble()
        val longEdge = maxOf(width, height).toDouble()
        val shortScale = if (shortEdge > maxShortEdge) maxShortEdge / shortEdge else 1.0
        val pixelScale = if (width.toLong() * height.toLong() > maxOutputPixels) {
            sqrt(maxOutputPixels.toDouble() / (width.toDouble() * height.toDouble()))
        } else {
            1.0
        }
        val maxEdgeScale = if (longEdge > maxSingleEdge) maxSingleEdge / longEdge else 1.0
        val ratio = minOf(shortScale, pixelScale, maxEdgeScale, 1.0)
        if (ratio >= 1.0) return width to height

        var newWidth = (width * ratio).roundToInt().coerceIn(1, maxSingleEdge)
        var newHeight = (height * ratio).roundToInt().coerceIn(1, maxSingleEdge)
        while (newWidth.toLong() * newHeight.toLong() > maxOutputPixels && (newWidth > 1 || newHeight > 1)) {
            if (newWidth >= newHeight && newWidth > 1) newWidth-- else if (newHeight > 1) newHeight--
        }
        return newWidth to newHeight
    }

    private fun scaleDownIfNeeded(
        bitmap: Bitmap,
        maxShortEdge: Int,
        maxOutputPixels: Long,
        maxSingleEdge: Int
    ): Bitmap {
        val (newW, newH) = computeScaledDimensions(
            width = bitmap.width,
            height = bitmap.height,
            maxShortEdge = maxShortEdge,
            maxOutputPixels = maxOutputPixels,
            maxSingleEdge = maxSingleEdge
        )
        if (newW == bitmap.width && newH == bitmap.height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    private fun scaleThumbnailBox(bitmap: Bitmap, maxBoxPx: Int): Bitmap {
        val maxEdge = maxOf(bitmap.width, bitmap.height)
        val pixels = bitmap.width.toLong() * bitmap.height.toLong()
        if (maxEdge <= maxBoxPx && pixels <= MAX_THUMB_DECODE_PIXELS) return bitmap
        val edgeScale = maxBoxPx.toDouble() / maxEdge.toDouble()
        val pixelScale = sqrt(MAX_THUMB_DECODE_PIXELS.toDouble() / pixels.toDouble())
        val ratio = minOf(edgeScale, pixelScale, 1.0)
        val newW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }

    private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(file.absolutePath).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_NORMAL
            )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}
