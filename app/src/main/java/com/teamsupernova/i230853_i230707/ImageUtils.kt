package com.teamsupernova.i230853_i230707

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.Size
import java.io.File
import java.util.concurrent.Executors

/*
  Shrinks photos before they are uploaded (JPEG files) and loads gallery thumbnails.
  Pictures from the server are shown with Glide (Media.kt).
  Slow work runs on background threads; results come back on the main thread.
 */
object ImageUtils {

    // Longest side in pixels after shrinking
    const val AVATAR_SIZE = 320
    const val COVER_SIZE = 1080
    const val POST_SIZE = 1080

    // Decoded pictures are kept in memory (up to 1/8 of the app's memory) so lists don't decode them again
    private val cache = object : LruCache<String, Bitmap>((Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    // Two background threads for decoding, and a handler to come back to the main (UI) thread
    private val worker = Executors.newFixedThreadPool(2)
    private val mainThread = Handler(Looper.getMainLooper())

    // Photo → smaller JPEG file ready to upload. Slow for big photos, so call it off the main thread.
    fun compressToFile(context: Context, uri: Uri, maxSize: Int, square: Boolean, target: File, quality: Int = 80): File? {
        return try {
            var bitmap = decodeScaled(context, uri, maxSize) ?: return null
            if (square) bitmap = cropSquare(bitmap)
            target.parentFile?.mkdirs()
            target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, quality, it) }
            target
        } catch (e: Exception) {
            null
        }
    }

    // Small preview of a photo on the phone (gallery grid, Create post), loaded in the background
    fun thumbnail(context: Context, uri: Uri, size: Int, onDone: (Bitmap?) -> Unit) {
        val key = "thumb:$size:$uri"
        cache.get(key)?.let { onDone(it); return }
        val appContext = context.applicationContext
        worker.execute {
            val bitmap = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    appContext.contentResolver.loadThumbnail(uri, Size(size, size), null)
                } else {
                    decodeScaled(appContext, uri, size)
                }
            } catch (e: Exception) {
                null
            }
            bitmap?.let { cache.put(key, it) }
            mainThread.post { onDone(bitmap) }
        }
    }

    // Loads the photo already shrunk, so a 12-megapixel camera photo never sits in memory full size
    private fun decodeScaled(context: Context, uri: Uri, maxSize: Int): Bitmap? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            // Android 9+: ImageDecoder also turns sideways camera photos the right way up
            val source = ImageDecoder.createSource(context.contentResolver, uri)
            return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                val width = info.size.width
                val height = info.size.height
                val scale = minOf(1f, maxSize.toFloat() / maxOf(width, height))
                decoder.setTargetSize((width * scale).toInt().coerceAtLeast(1), (height * scale).toInt().coerceAtLeast(1))
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        }

        // Older phones: read only the size first, then load a smaller copy
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSize) sample *= 2

        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        val bitmap = context.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        } ?: return null

        val scale = minOf(1f, maxSize.toFloat() / maxOf(bitmap.width, bitmap.height))
        if (scale >= 1f) return bitmap
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).toInt(), (bitmap.height * scale).toInt(), true)
    }

    // Middle square of the photo, for round profile pictures
    private fun cropSquare(bitmap: Bitmap): Bitmap {
        val side = minOf(bitmap.width, bitmap.height)
        val x = (bitmap.width - side) / 2
        val y = (bitmap.height - side) / 2
        return Bitmap.createBitmap(bitmap, x, y, side, side)
    }
}