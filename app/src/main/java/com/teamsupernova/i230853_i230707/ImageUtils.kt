package com.teamsupernova.i230853_i230707

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import android.util.Size
import android.view.View
import android.widget.ImageView
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors

/*
  Shrinks photos before they are uploaded (JPEG files) and loads gallery thumbnails.
  (The Base64 helpers are still used by the screens that haven't moved to the web services yet.)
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

    // Photo → smaller JPEG → Base64 text. Slow for big photos, so call it off the main thread.
    fun encode(context: Context, uri: Uri, maxSize: Int, square: Boolean, quality: Int = 75): String? {
        return try {
            var bitmap = decodeScaled(context, uri, maxSize) ?: return null
            if (square) bitmap = cropSquare(bitmap)
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        } catch (e: Exception) {
            null
        }
    }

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

    // Base64 text → picture (null if there is no picture). Fine for small pictures like avatars.
    fun decode(base64: String?): Bitmap? {
        if (base64.isNullOrEmpty()) return null
        val key = "${base64.length}:${base64.hashCode()}"
        cache.get(key)?.let { return it }
        return try {
            val bytes = Base64.decode(base64, Base64.NO_WRAP)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.also { cache.put(key, it) }
        } catch (e: IllegalArgumentException) {
            null
        }
    }

    // A picture already decoded under this key, or null
    fun cached(key: String): Bitmap? = cache.get(key)

    // Big Base64 picture → decoded on a background thread, shrunk to maxSize, cached under key
    fun decodeAsync(key: String, base64: String?, maxSize: Int, onDone: (Bitmap?) -> Unit) {
        cache.get(key)?.let { onDone(it); return }
        if (base64.isNullOrEmpty()) {
            onDone(null)
            return
        }
        worker.execute {
            val bitmap = try {
                val bytes = Base64.decode(base64, Base64.NO_WRAP)
                // Read only the size first, then decode a smaller copy if it's bigger than needed
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSize) sample *= 2
                val options = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            } catch (e: Exception) {
                null
            }
            bitmap?.let { cache.put(key, it) }
            mainThread.post { onDone(bitmap) }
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

    // Shows the photo if there is one; otherwise hides the ImageView so the initials underneath show
    fun showPhoto(imageView: ImageView, base64: String?) {
        val bitmap = decode(base64)
        imageView.setImageBitmap(bitmap)
        imageView.visibility = if (bitmap != null) View.VISIBLE else View.GONE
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