package com.teamsupernova.i230853_i230707

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.Color
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Bundle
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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener

/*
  EXTRA SCREEN · Incoming call
  Someone is calling: their picture, name and the kind of call, ringing until you Accept or Decline
  (or they give up). Opened by the app when a call comes in, or from the call notification.
 */
class IncomingCallActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_CALL_ID = "extra_call_id"
    }

    private lateinit var me: String
    private var call: CallSession? = null
    private var ringtone: Ringtone? = null
    private var answered = false
    private var statusListener: ValueEventListener? = null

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

        val uid = FirebaseAuth.getInstance().currentUser?.uid
        val callId = intent.getStringExtra(EXTRA_CALL_ID)
        if (uid == null || callId == null) {
            finish()
            return
        }
        me = uid
        NotificationManagerCompat.from(this).cancel(callId.hashCode())

        findViewById<View>(R.id.ll_incoming_decline).setOnClickListener { decline() }
        findViewById<View>(R.id.ll_incoming_accept).setOnClickListener {
            if (hasCallPermissions()) accept() else askPermissions.launch(callPermissions())
        }

        // Follow the call: if the caller hangs up (or it times out), stop ringing and close
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val session = CallSession.from(snapshot)
                if (session == null || session.status != CallStore.STATUS_RINGING) {
                    if (!answered) {
                        Toast.makeText(this@IncomingCallActivity, R.string.call_missed_toast, Toast.LENGTH_SHORT).show()
                        finish()
                    }
                    return
                }
                if (call == null) show(session)
                call = session
            }

            override fun onCancelled(error: DatabaseError) = finish()
        }
        CallStore.session(callId).addValueEventListener(listener)
        statusListener = listener
    }

    private fun show(session: CallSession) {
        val caller = session.caller
        findViewById<TextView>(R.id.tv_incoming_kind)
            .setText(if (session.video) R.string.call_incoming_video else R.string.call_incoming_voice)
        findViewById<ImageView>(R.id.iv_incoming_accept)
            .setImageResource(if (session.video) R.drawable.ic_videocam else R.drawable.ic_call)
        val avatar = findViewById<TextView>(R.id.tv_incoming_avatar)
        avatar.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(caller)))
        Session.usersRef().child(caller).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val name = Session.displayName(snapshot)
                findViewById<TextView>(R.id.tv_incoming_name).text = name
                avatar.text = Session.initialsOf(name)
                ImageUtils.showPhoto(findViewById(R.id.iv_incoming_avatar), snapshot.child("photo").getValue(String::class.java))
            }

            override fun onCancelled(error: DatabaseError) {}
        })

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

    private fun accept() {
        val session = call ?: return
        answered = true
        CallStore.setStatus(session.id, CallStore.STATUS_ACCEPTED)
        CallStore.clearIncoming(me)
        val screen = if (session.video) VideoCallActivity::class.java else VoiceCallActivity::class.java
        val intent = Intent(this, screen)
        intent.putExtra(VoiceCallActivity.EXTRA_CALL_ID, session.id)
        startActivity(intent)
        finish()
    }

    private fun decline() {
        val session = call
        answered = true
        if (session != null) {
            CallStore.setStatus(session.id, CallStore.STATUS_DECLINED)
        }
        CallStore.clearIncoming(me)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        ringtone?.stop()
        val callId = intent.getStringExtra(EXTRA_CALL_ID) ?: return
        statusListener?.let { CallStore.session(callId).removeEventListener(it) }
    }
}
