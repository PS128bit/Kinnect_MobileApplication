package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.view.WindowManager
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
  SCREEN 22 · Voice call
  A real voice call through Agora: "Calling…", then a timer once the other person picks up.
  Mute and speaker work; the red button hangs up for both. Opened from the phone icon in a Chat or by accepting a call.
 */
class VoiceCallActivity : AppCompatActivity(), CallController.Ui {

    companion object {
        const val EXTRA_CALL_ID = "extra_call_id"
    }

    private var controller: CallController? = null
    private lateinit var tvTimer: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Dark teal screen, so the status bar and navigation bar icons are white
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_voice_call)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }
        // Keep the screen on during the call
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val me = FirebaseAuth.getInstance().currentUser?.uid
        val callId = intent.getStringExtra(EXTRA_CALL_ID)
        if (me == null || callId == null) {
            finish()
            return
        }
        tvTimer = findViewById(R.id.tv_call_timer)

        // Back = hang up, so a call never keeps running behind another screen
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = hangUp()
        })
        findViewById<View>(R.id.iv_call_end).setOnClickListener { hangUp() }

        // Mute: dimmed mic = muted. Speaker: bright = loudspeaker on.
        val mute = findViewById<ImageView>(R.id.iv_call_mute)
        mute.setOnClickListener {
            val running = controller ?: return@setOnClickListener
            running.setMuted(!running.muted)
            showButtons()
        }
        findViewById<ImageView>(R.id.iv_call_speaker).setOnClickListener {
            val running = controller ?: return@setOnClickListener
            running.setSpeaker(!running.speaker)
            showButtons()
        }
        findViewById<View>(R.id.iv_call_captions).visibility = View.INVISIBLE
        showButtons()

        // The phone was turned during the call: carry on with the same call
        val existing = CallController.active
        if (existing != null && existing.call.id == callId) {
            controller = existing
            existing.ui = this
            showPerson(existing.call.otherThan(me))
            showButtons()
            existing.refresh()
            return
        }

        CallStore.session(callId).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val call = CallSession.from(snapshot)
                if (call == null || isFinishing) {
                    finish()
                    return
                }
                showPerson(call.otherThan(me))
                controller = CallController(this@VoiceCallActivity, call, me, this@VoiceCallActivity)
                controller?.start(null)
            }

            override fun onCancelled(error: DatabaseError) = finish()
        })
    }

    private fun showPerson(uid: String) {
        val avatar = findViewById<TextView>(R.id.tv_call_avatar)
        avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(uid)))
        Session.usersRef().child(uid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                findViewById<TextView>(R.id.tv_call_name).text = name
                avatar.text = Session.initialsOf(name)
                ImageUtils.showPhoto(findViewById(R.id.iv_call_avatar), snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    private fun showButtons() {
        findViewById<View>(R.id.iv_call_mute).alpha = if (controller?.muted == true) 0.5f else 1f
        findViewById<View>(R.id.iv_call_speaker).alpha = if (controller?.speaker == true) 1f else 0.5f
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

    override fun close() {
        if (!isFinishing) finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        // Leaving the screen any other way still ends the call (but not when it's only turning)
        if (!isChangingConfigurations) controller?.hangUp()
    }
}
