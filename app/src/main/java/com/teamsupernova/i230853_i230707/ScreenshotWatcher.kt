package com.teamsupernova.i230853_i230707

import android.app.Activity
import android.database.ContentObserver
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import androidx.annotation.RequiresApi

/*
  Notices screenshots while a screen is open.
  Android 14+: the system tells us directly (registerScreenCaptureCallback).
  Older phones: we watch the photo gallery (MediaStore) for a new picture that looks like a screenshot.
 */
class ScreenshotWatcher(private val activity: Activity, private val onScreenshot: () -> Unit) {

    companion object {
        // One screenshot can change the gallery more than once: ignore repeats within 3 seconds
        private const val REPEAT_WINDOW = 3000L
        // A gallery picture counts only if it was added in the last 15 seconds
        private const val FRESH_SECONDS = 15
    }

    private val mainThread = Handler(Looper.getMainLooper())
    private var lastReport = 0L
    private var callback: Any? = null

    private val observer = object : ContentObserver(mainThread) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            if (looksLikeScreenshot()) report()
        }
    }

    fun start() {
        if (Build.VERSION.SDK_INT >= 34) {
            startCallback()
        } else {
            activity.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        }
    }

    fun stop() {
        if (Build.VERSION.SDK_INT >= 34) {
            stopCallback()
        } else {
            activity.contentResolver.unregisterContentObserver(observer)
        }
    }

    @RequiresApi(34)
    private fun startCallback() {
        val screenCapture = Activity.ScreenCaptureCallback { report() }
        activity.registerScreenCaptureCallback(activity.mainExecutor, screenCapture)
        callback = screenCapture
    }

    @RequiresApi(34)
    private fun stopCallback() {
        (callback as? Activity.ScreenCaptureCallback)?.let { activity.unregisterScreenCaptureCallback(it) }
        callback = null
    }

    private fun report() {
        val now = System.currentTimeMillis()
        if (now - lastReport < REPEAT_WINDOW) return
        lastReport = now
        onScreenshot()
    }

    // The newest gallery picture: new, and named / filed as a screenshot. Without photo permission we can't
    // read it, so any brand-new picture while the chat is open counts.
    private fun looksLikeScreenshot(): Boolean = try {
        val projection = arrayOf(MediaStore.Images.Media.DISPLAY_NAME, MediaStore.Images.Media.DATA, MediaStore.Images.Media.DATE_ADDED)
        activity.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            if (!cursor.moveToFirst()) return@use true
            val name = cursor.getString(0) ?: ""
            val path = cursor.getString(1) ?: ""
            val added = cursor.getLong(2)
            val fresh = System.currentTimeMillis() / 1000 - added <= FRESH_SECONDS
            fresh && (name + path).lowercase().contains("screenshot")
        } ?: true
    } catch (e: SecurityException) {
        true
    }
}
