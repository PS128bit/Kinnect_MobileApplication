package com.teamsupernova.i230853_i230707

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.view.MotionEvent
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FallbackStrategy
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.io.File

/*
  SCREEN 09 · Camera
  Live story camera (CameraX): tap the shutter for a photo, hold it for a video (up to 15 s).
  Gallery picks a photo or video from the phone. Everything goes on to the Story editor.
 */
class CameraActivity : AppCompatActivity() {

    companion object {
        private const val MAX_VIDEO_MS = 15_000L
    }

    private lateinit var previewView: PreviewView
    private lateinit var tvHint: TextView
    private lateinit var shutter: View

    private var lensFacing = CameraSelector.LENS_FACING_BACK
    private var flashOn = false
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var recording: Recording? = null

    // Runtime permissions: camera (needed) and microphone (for video sound)
    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasPermission(Manifest.permission.CAMERA)) startCamera() else tvHint.setText(R.string.camera_need_access)
    }

    // System photo picker: photos and videos
    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            val isVideo = contentResolver.getType(uri)?.startsWith("video") == true
            openEditor(uri, isVideo)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark screen, so the status bar and navigation bar icons are white
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_camera)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        previewView = findViewById(R.id.pv_camera_preview)
        tvHint = findViewById(R.id.tv_camera_hint)
        shutter = findViewById(R.id.v_camera_shutter)

        // X: close the camera
        findViewById<View>(R.id.iv_camera_close).setOnClickListener { finish() }

        // Gallery thumbnail: pick a photo or video from the phone
        findViewById<View>(R.id.iv_camera_gallery).setOnClickListener {
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }

        // Flash on / off for photos (dimmed icon = off)
        val ivFlash = findViewById<ImageView>(R.id.iv_camera_flash)
        ivFlash.alpha = 0.5f
        ivFlash.setOnClickListener {
            flashOn = !flashOn
            ivFlash.alpha = if (flashOn) 1f else 0.5f
            imageCapture?.flashMode = if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF
        }

        // Switch between the back and front camera
        findViewById<View>(R.id.iv_camera_flip).setOnClickListener {
            if (recording != null) return@setOnClickListener
            lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                CameraSelector.LENS_FACING_FRONT
            } else {
                CameraSelector.LENS_FACING_BACK
            }
            startCamera()
        }

        // Tools the app doesn't have
        for (id in intArrayOf(R.id.iv_camera_brightness, R.id.rl_camera_effects)) {
            findViewById<View>(id).setOnClickListener { toast(R.string.create_option_unavailable) }
        }

        // Modes: STORY is this screen, POST opens Create post, the rest aren't available
        findViewById<View>(R.id.ll_mode_post).setOnClickListener {
            startActivity(Intent(this, CreatePostActivity::class.java))
            finish()
        }
        for (id in intArrayOf(R.id.ll_mode_text, R.id.ll_mode_live, R.id.ll_mode_boomerang)) {
            findViewById<View>(id).setOnClickListener { toast(R.string.create_option_unavailable) }
        }

        // Shutter: tap = photo, hold = video until you let go
        shutter.setOnClickListener { takePhoto() }
        shutter.setOnLongClickListener {
            startRecording()
            true
        }
        shutter.setOnTouchListener { _, event ->
            if ((event.action == MotionEvent.ACTION_UP || event.action == MotionEvent.ACTION_CANCEL) && recording != null) {
                recording?.stop()
            }
            false
        }

        if (hasPermission(Manifest.permission.CAMERA)) {
            startCamera()
        } else {
            askPermissions.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
    }

    private fun hasPermission(permission: String) =
        ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED

    // Connects the preview, photo and video outputs to the chosen camera
    private fun startCamera() {
        val providerFuture = ProcessCameraProvider.getInstance(this)
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().build()
            preview.setSurfaceProvider(previewView.surfaceProvider)
            val photo = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF)
                .build()
            // SD quality keeps a 15 second video small enough for the database
            val recorder = Recorder.Builder()
                .setQualitySelector(QualitySelector.from(Quality.SD, FallbackStrategy.lowerQualityOrHigherThan(Quality.SD)))
                .build()
            val video = VideoCapture.withOutput(recorder)
            val selector = CameraSelector.Builder().requireLensFacing(lensFacing).build()
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, preview, photo, video)
                imageCapture = photo
                videoCapture = video
                tvHint.setText(R.string.camera_hint)
            } catch (e: Exception) {
                tvHint.setText(R.string.camera_unavailable)
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun newFile(extension: String): File {
        val folder = File(cacheDir, "camera").apply { mkdirs() }
        return File(folder, "story_${System.currentTimeMillis()}.$extension")
    }

    private fun takePhoto() {
        val capture = imageCapture ?: return
        if (recording != null) return
        val file = newFile("jpg")
        capture.takePicture(
            ImageCapture.OutputFileOptions.Builder(file).build(),
            ContextCompat.getMainExecutor(this),
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) = openEditor(Uri.fromFile(file), false)
                override fun onError(exception: ImageCaptureException) = toast(R.string.camera_failed)
            }
        )
    }

    // Microphone permission is checked right here before sound is turned on
    @SuppressLint("MissingPermission")
    private fun startRecording() {
        val capture = videoCapture ?: return
        val file = newFile("mp4")
        val options = FileOutputOptions.Builder(file).setDurationLimitMillis(MAX_VIDEO_MS).build()
        var pending = capture.output.prepareRecording(this, options)
        if (hasPermission(Manifest.permission.RECORD_AUDIO)) pending = pending.withAudioEnabled()

        shutter.scaleX = 1.15f
        shutter.scaleY = 1.15f
        recording = pending.start(ContextCompat.getMainExecutor(this)) { event ->
            when (event) {
                is VideoRecordEvent.Status -> {
                    val seconds = event.recordingStats.recordedDurationNanos / 1_000_000_000L
                    tvHint.text = getString(R.string.camera_recording, seconds)
                }
                is VideoRecordEvent.Finalize -> {
                    recording = null
                    shutter.scaleX = 1f
                    shutter.scaleY = 1f
                    tvHint.setText(R.string.camera_hint)
                    // Reaching the time limit still leaves a good video
                    val ok = !event.hasError() || event.error == VideoRecordEvent.Finalize.ERROR_DURATION_LIMIT_REACHED
                    if (ok) openEditor(Uri.fromFile(file), true) else toast(R.string.camera_video_short)
                }
            }
        }
    }

    // Story editor gets the photo / video; the camera closes so Back from the editor returns to where you were
    private fun openEditor(uri: Uri, isVideo: Boolean) {
        val intent = Intent(this, StoryEditorActivity::class.java)
        intent.putExtra(StoryEditorActivity.EXTRA_URI, uri.toString())
        intent.putExtra(StoryEditorActivity.EXTRA_IS_VIDEO, isVideo)
        startActivity(intent)
        finish()
    }

    private fun toast(message: Int) = Toast.makeText(this, message, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        super.onDestroy()
        recording?.stop()
    }
}
