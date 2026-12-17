package com.clipvault.app.domain

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34])
class ImageCompressorTest {

    @Test
    fun calculatesInSampleSizeFor64BitPixelAndDimCaps() {
        assertEquals(
            1,
            ImageCompressor.calculateInSampleSize(
                width = 1080,
                height = 9000,
                maxPixels = ImageCompressor.MAX_DECODE_PIXELS,
                maxSingleDim = ImageCompressor.MAX_WEBP_DIM_PX
            )
        )
        assertEquals(
            2,
            ImageCompressor.calculateInSampleSize(
                width = 6000,
                height = 4000,
                maxPixels = ImageCompressor.MAX_DECODE_PIXELS,
                maxSingleDim = ImageCompressor.MAX_WEBP_DIM_PX
            )
        )
    }

    @Test
    fun scalesScrollingScreenshotWithoutCrushingWidth() {
        val (w, h) = ImageCompressor.computeScaledDimensions(1080, 9000)
        assertEquals(705, w)
        assertEquals(5879, h)
        assertTrue(w >= 650)
        assertTrue(w.toLong() * h.toLong() <= ImageCompressor.MAX_OUTPUT_PIXELS)
    }

    @Test
    fun rejectsNonImageFileSafely() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val textFile = File(context.cacheDir, "fake_img_${System.nanoTime()}.png").apply {
            writeText("not a valid image payload")
        }
        val result = ImageCompressor.compressUriToStagedWebp(
            context = context,
            uri = Uri.fromFile(textFile),
            ioDispatcher = Dispatchers.Unconfined
        )
        textFile.delete()
        assertNull(result)
    }

    @Test
    fun compressesAndResizesOversizedPngToStagedWebp() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val srcFile = File(context.cacheDir, "big_test_${System.nanoTime()}.png")
        val bigBitmap = Bitmap.createBitmap(2000, 1000, Bitmap.Config.ARGB_8888)
        FileOutputStream(srcFile).use { out ->
            bigBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bigBitmap.recycle()

        val result = ImageCompressor.compressUriToStagedWebp(
            context = context,
            uri = Uri.fromFile(srcFile),
            ioDispatcher = Dispatchers.Unconfined
        )
        srcFile.delete()

        assertNotNull(result)
        val compressed = result!!
        assertTrue(compressed.stagedFile.exists())
        assertEquals(64, compressed.sha256.length)

        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(compressed.stagedFile.absolutePath, bounds)
        assertTrue(bounds.outWidth <= 1440 || bounds.outHeight <= 1440)
        assertTrue(bounds.outWidth.toLong() * bounds.outHeight.toLong() <= ImageCompressor.MAX_OUTPUT_PIXELS)
        compressed.stagedFile.delete()
    }
}
