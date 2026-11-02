package com.teamsupernova.i230853_i230707

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.ValueEventListener
import io.agora.rtc2.ChannelMediaOptions
import io.agora.rtc2.Constants
import io.agora.rtc2.IRtcEngineEventHandler
import io.agora.rtc2.RtcEngine
import io.agora.rtc2.RtcEngineConfig
import io.agora.rtc2.video.VideoCanvas

/*
  Runs one call for the Voice call and Video call screens: joins the Agora channel (with a token made by AgoraToken),
  follows the call's status in the database, counts the time once the other person joins,
  and hangs up cleanly from either side. The caller gives up after 30 seconds of ringing (missed call).
  It lives on while the screen is turned (the new screen picks it up again through CallController.active).
 */
class CallController(
    context: Context,
    val call: CallSession,
    private val me: String,
    var ui: Ui
) {

    interface Ui {
        fun showStatus(text: String)
        fun showTimer(seconds: Int)
        // Video calls: put the other person's picture on screen
        fun showRemoteVideo(view: SurfaceView) {}
        fun close()
    }

    companion object {
        private const val RING_TIMEOUT = 30_000L

        // The call in progress, if any
        var active: CallController? = null
            private set
    }

    private val context = context.applicationContext
    // Last status line, mute and speaker: shown again after the screen turns
    private var lastStatus = ""
    var muted = false
        private set
    var speaker = false
        private set

    private val isCaller = me == call.caller
    private val mainThread = Handler(Looper.getMainLooper())
    private var engine: RtcEngine? = null
    private var connectedAt = 0L
    private var finished = false
    private val statusRef = CallStore.session(call.id).child("status")
    private var statusListener: ValueEventListener? = null

    private val tick = object : Runnable {
        override fun run() {
            ui.showTimer(seconds())
            mainThread.postDelayed(this, 1000)
        }
    }

    // Nobody answered in time
    private val ringTimeout = Runnable { if (connectedAt == 0L) hangUp() }

    // Agora tells us when the other person joins or leaves (on its own thread, so hop back to the main one)
    private val events = object : IRtcEngineEventHandler() {
        override fun onUserJoined(uid: Int, elapsed: Int) {
            mainThread.post { onConnected(uid) }
        }

        override fun onUserOffline(uid: Int, reason: Int) {
            mainThread.post { hangUp() }
        }
    }

    fun start(localVideo: SurfaceView?) {
        if (BuildConfig.AGORA_APP_ID.isBlank()) {
            showStatus(context.getString(R.string.call_no_app_id))
            mainThread.postDelayed({ hangUp() }, 2500)
            return
        }
        showStatus(context.getString(if (isCaller) R.string.call_calling else R.string.call_connecting))

        val config = RtcEngineConfig()
        config.mContext = context
        config.mAppId = BuildConfig.AGORA_APP_ID
        config.mEventHandler = events
        val rtc = try {
            RtcEngine.create(config)
        } catch (e: Exception) {
            showStatus(context.getString(R.string.call_failed))
            mainThread.postDelayed({ hangUp() }, 2000)
            return
        }
        engine = rtc

        if (call.video) {
            rtc.enableVideo()
            localVideo?.let { rtc.setupLocalVideo(VideoCanvas(it, VideoCanvas.RENDER_MODE_HIDDEN, 0)) }
            rtc.startPreview()
        }
        // Voice calls start on the earpiece, video calls on the loudspeaker
        speaker = call.video
        rtc.setDefaultAudioRoutetoSpeakerphone(call.video)

        val options = ChannelMediaOptions()
        options.channelProfile = Constants.CHANNEL_PROFILE_COMMUNICATION
        options.clientRoleType = Constants.CLIENT_ROLE_BROADCASTER
        options.publishMicrophoneTrack = true
        options.publishCameraTrack = call.video
        options.autoSubscribeAudio = true
        options.autoSubscribeVideo = call.video
        // Projects with an App Certificate need a token for the channel; uid 0 = Agora picks one
        val certificate = BuildConfig.AGORA_APP_CERTIFICATE
        val token = if (certificate.isBlank()) null
        else AgoraToken.build(BuildConfig.AGORA_APP_ID, certificate, call.id, 0)
        rtc.joinChannel(token, call.id, 0, options)

        active = this
        watchStatus()
        if (isCaller) mainThread.postDelayed(ringTimeout, RING_TIMEOUT)
    }

    private fun showStatus(text: String) {
        lastStatus = text
        ui.showStatus(text)
    }

    // A new screen took over (after turning the phone): show where the call is
    fun refresh() {
        if (connectedAt != 0L) ui.showTimer(seconds()) else ui.showStatus(lastStatus)
    }

    // Declined / ended / missed by the other side closes this screen too
    private fun watchStatus() {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                when (snapshot.getValue(String::class.java)) {
                    CallStore.STATUS_ACCEPTED -> if (connectedAt == 0L) showStatus(context.getString(R.string.call_connecting))
                    CallStore.STATUS_DECLINED -> {
                        showStatus(context.getString(R.string.call_declined))
                        mainThread.postDelayed({ hangUp(CallStore.STATUS_DECLINED) }, 1200)
                    }
                    CallStore.STATUS_ENDED -> hangUp(CallStore.STATUS_ENDED)
                    CallStore.STATUS_MISSED -> hangUp(CallStore.STATUS_MISSED)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        statusRef.addValueEventListener(listener)
        statusListener = listener
    }

    private fun onConnected(uid: Int) {
        if (connectedAt != 0L || finished) return
        connectedAt = System.currentTimeMillis()
        mainThread.removeCallbacks(ringTimeout)
        mainThread.post(tick)
        if (call.video) {
            val remote = SurfaceView(context)
            engine?.setupRemoteVideo(VideoCanvas(remote, VideoCanvas.RENDER_MODE_HIDDEN, uid))
            ui.showRemoteVideo(remote)
        }
    }

    private fun seconds(): Int = if (connectedAt == 0L) 0 else ((System.currentTimeMillis() - connectedAt) / 1000).toInt()

    // Red button, the other person leaving, or the status changing: leave the channel and close (only once).
    // statusFromOther = the status the other side already set (then it isn't written again).
    fun hangUp(statusFromOther: String? = null) {
        if (finished) return
        finished = true
        val seconds = seconds()
        val status = statusFromOther ?: when {
            connectedAt != 0L -> CallStore.STATUS_ENDED
            isCaller -> CallStore.STATUS_MISSED
            else -> CallStore.STATUS_DECLINED
        }
        if (statusFromOther == null) CallStore.setStatus(call.id, status)
        CallStore.clearIncoming(call.callee)
        // The caller writes the call log (once) for both people
        if (isCaller) CallStore.log(call, status, seconds)
        release()
        ui.close()
    }

    fun setMuted(on: Boolean) {
        muted = on
        engine?.muteLocalAudioStream(on)
    }

    fun setSpeaker(on: Boolean) {
        speaker = on
        engine?.setEnableSpeakerphone(on)
    }

    fun setCameraOff(off: Boolean) {
        engine?.muteLocalVideoStream(off)
        if (off) engine?.stopPreview() else engine?.startPreview()
    }

    fun switchCamera() {
        engine?.switchCamera()
    }

    fun release() {
        mainThread.removeCallbacksAndMessages(null)
        statusListener?.let { statusRef.removeEventListener(it) }
        statusListener = null
        engine?.let {
            it.leaveChannel()
            if (call.video) it.stopPreview()
        }
        engine = null
        RtcEngine.destroy()
        if (active == this) active = null
    }
}
