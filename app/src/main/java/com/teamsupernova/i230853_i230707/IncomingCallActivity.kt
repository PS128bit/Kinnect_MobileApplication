package com.teamsupernova.i230853_i230707

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/*
  EXTRA SCREEN · Incoming call
  Someone is calling: their picture, name and the kind of call, ringing until you Accept or Decline
  (or they give up). Opened by the app when a call comes in, or from the call notification.
  The call's status is asked from our server every second, so it closes as soon as the caller hangs up.
 */
class IncomingCallActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CALL_ID = "extra_call_id"
        private const val POLL_MS = 1_000L
    }

    private lateinit var me: String
    private var call: CallSession? = null
    private var ringtone: Ringtone? = null
    private var answered = false
    private lateinit var callId: String
    private val handler = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            check()
            handler.postDelayed(this, POLL_MS)
        }
    }

    // Microphone (and camera for video) are needed before picking up
    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasCallPermissions()) accept() else Toast.makeText(this, R.string.call_need_permissions, Toast.LENGTH_SHORT).show()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_incoming_call)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val uid = Account.userId
        val id = intent.getStringExtra(EXTRA_CALL_ID)
        if (uid == null || id == null) {
            finish()
            return
        }
        me = uid
        callId = id
        NotificationManagerCompat.from(this).cancel(callId.hashCode())

        findViewById<View>(R.id.ll_incoming_decline).setOnClickListener { decline() }
        findViewById<View>(R.id.ll_incoming_accept).setOnClickListener {
            if (hasCallPermissions()) accept() else askPermissions.launch(callPermissions())
        }

        // Follow the call: if the caller hangs up (or it times out), stop ringing and close
        handler.post(poll)
    }

    private fun check() {
        CallStore.get(callId, tag = this) { session, result ->
            if (answered || isFinishing) return@get
            if (session == null) {
                // No connection: keep ringing and ask again; the call is gone: close
                if (result.status == 403 || result.status == 404) finish()
                return@get
            }
            if (session.status != CallStore.STATUS_RINGING) {
                Toast.makeText(this, R.string.call_missed_toast, Toast.LENGTH_SHORT).show()
                finish()
                return@get
            }
            if (call == null) show(session)
            call = session
        }
    }

    private fun show(session: CallSession) {
        val caller = session.caller
        findViewById<TextView>(R.id.tv_incoming_kind)
            .setText(if (session.video) R.string.call_incoming_video else R.string.call_incoming_voice)
        findViewById<ImageView>(R.id.iv_incoming_accept)
            .setImageResource(if (session.video) R.drawable.ic_videocam else R.drawable.ic_call)
        val avatar = findViewById<TextView>(R.id.tv_incoming_avatar)
        avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(caller)))
        LocalDb.user(caller)?.let { person ->
            findViewById<TextView>(R.id.tv_incoming_name).text = person.name
            avatar.text = Session.initialsOf(person.name)
            Media.showAvatar(findViewById(R.id.iv_incoming_avatar), person.photo)
        }

        // The phone's ringtone, on a loop until answered
        ringtone = RingtoneManager.getRingtone(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE))
        if (android.os.Build.VERSION.SDK_INT >= 28) ringtone?.isLooping = true
        ringtone?.play()
    }

    private fun callPermissions(): Array<String> =
        if (call?.video == true) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        else arrayOf(Manifest.permission.RECORD_AUDIO)

    private fun hasCallPermissions() = callPermissions().all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    // Picks up on the server first, so the caller's screen starts counting; then the call screen joins the channel
    private fun accept() {
        val session = call ?: return
        if (answered) return
        answered = true
        handler.removeCallbacks(poll)
        ringtone?.stop()
        CallStore.answer(session.id, accept = true) { ok ->
            if (!ok) {
                Toast.makeText(this, R.string.call_missed_toast, Toast.LENGTH_SHORT).show()
                finish()
                return@answer
            }
            val screen = if (session.video) VideoCallActivity::class.java else VoiceCallActivity::class.java
            val intent = Intent(this, screen)
            intent.putExtra(VoiceCallActivity.EXTRA_CALL_ID, session.id)
            startActivity(intent)
            finish()
        }
    }

    private fun decline() {
        answered = true
        CallStore.answer(callId, accept = false)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        ringtone?.stop()
        handler.removeCallbacks(poll)
        // Not Api.cancel: a decline sent just before closing must still reach the server
    }
}
