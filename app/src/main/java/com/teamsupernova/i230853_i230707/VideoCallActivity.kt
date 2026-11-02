package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.SurfaceView
import android.view.View
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener

/*
  EXTRA SCREEN · Video call
  A real video call through Agora: their video full screen, yours in the corner. Switch camera, camera on/off,
  mute, and the red button hangs up for both. Opened from the video icon in a Chat or by accepting a video call.
 */
class VideoCallActivity : AppCompatActivity(), CallController.Ui {

    companion object {
        const val EXTRA_CALL_ID = "extra_call_id"
    }

    private var controller: CallController? = null
    private lateinit var tvTimer: TextView
    private var muted = false
    private var cameraOff = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_video_call)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val me = FirebaseAuth.getInstance().currentUser?.uid
        val callId = intent.getStringExtra(EXTRA_CALL_ID)
        if (me == null || callId == null) {
            finish()
            return
        }
        tvTimer = findViewById(R.id.tv_video_timer)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = hangUp()
        })
        findViewById<View>(R.id.iv_video_end).setOnClickListener { hangUp() }
        findViewById<View>(R.id.iv_video_flip).setOnClickListener { controller?.switchCamera() }

        val mute = findViewById<ImageView>(R.id.iv_video_mute)
        mute.setOnClickListener {
            muted = !muted
            mute.alpha = if (muted) 0.5f else 1f
            controller?.setMuted(muted)
        }
        val camera = findViewById<ImageView>(R.id.iv_video_camera)
        camera.setOnClickListener {
            cameraOff = !cameraOff
            camera.alpha = if (cameraOff) 0.5f else 1f
            findViewById<View>(R.id.fl_video_local).visibility = if (cameraOff) View.INVISIBLE else View.VISIBLE
            controller?.setCameraOff(cameraOff)
        }

        CallStore.session(callId).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val call = CallSession.from(snapshot)
                if (call == null || isFinishing) {
                    finish()
                    return
                }
                showPerson(call.otherThan(me))
                // Your camera in the small box (on top of the other video)
                val local = SurfaceView(this@VideoCallActivity)
                local.setZOrderMediaOverlay(true)
                findViewById<FrameLayout>(R.id.fl_video_local).addView(local)
                controller = CallController(this@VideoCallActivity, call, me, this@VideoCallActivity)
                controller?.start(local)
            }

            override fun onCancelled(error: DatabaseError) = finish()
        })
    }

    private fun showPerson(uid: String) {
        val avatar = findViewById<TextView>(R.id.tv_video_avatar)
        avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
        Session.usersRef().child(uid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                findViewById<TextView>(R.id.tv_video_name).text = name
                avatar.text = Session.initialsOf(name)
                ImageUtils.showPhoto(findViewById(R.id.iv_video_avatar), snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun hangUp() {
        val running = controller
        if (running == null) finish() else running.hangUp()
    }

    override fun showStatus(text: String) {
        tvTimer.text = text
    }

    override fun showTimer(seconds: Int) {
        tvTimer.text = CallStore.clock(seconds)
    }

    // Their video arrived: it replaces their picture
    override fun showRemoteVideo(view: SurfaceView) {
        findViewById<View>(R.id.rl_video_avatar).visibility = View.GONE
        val remote = findViewById<FrameLayout>(R.id.fl_video_remote)
        remote.removeAllViews()
        remote.addView(view)
    }

    override fun close() {
        if (!isFinishing) finish()
    }

    // This screen doesn't restart when the phone turns (configChanges in the manifest), so leaving = hanging up
    override fun onDestroy() {
        super.onDestroy()
        controller?.hangUp()
    }
}
