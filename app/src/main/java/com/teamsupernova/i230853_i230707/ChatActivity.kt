package com.teamsupernova.i230853_i230707

import android.Manifest
import android.content.ClipData
import android.content.ActivityNotFoundException
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.View
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.ConcatAdapter
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
  SCREEN 21 · Chat
  A conversation: text, photos, videos, files and shared posts. Long-press a message to reply, heart it, copy it,
  or (your own, within 5 minutes) edit or delete it. Header shows "Active now" / last seen.
  Messages are read from SQLite (works offline) and the server is asked for new ones every 2 seconds while open;
  what you send waits in the sync queue ("Sending…") until there is a connection.
  Taking a screenshot here adds "Anas took a screenshot" to the chat and notifies the other person.
  The phone and video icons start Agora calls; finished calls show up here as "Voice call · 02:31".
  Opened from Chats, Other profile, a story reply or Share.
 */
class ChatActivity : AppCompatActivity() {

    companion object {
        // The person this chat is with
        const val EXTRA_UID = "extra_uid"
        // How often the open chat asks for new messages
        private const val POLL_MS = 2_000L
        // A time divider when an hour passes between messages
        private const val GAP = 60 * 60 * 1000L
        // The chat on screen right now: its push notifications aren't shown
        var openChatId: String? = null
            private set
    }

    private lateinit var me: String
    private lateinit var otherUid: String
    private lateinit var chatId: String
    private var other: Person? = null

    private var messages = listOf<Message>()
    private val rows = mutableListOf<MessageAdapter.Row>()
    private lateinit var adapter: MessageAdapter
    private lateinit var list: RecyclerView
    private lateinit var intro: View
    private var theirLastRead = 0L
    private var onScreen = false
    // Newest message of theirs already marked as read
    private var readUpTo = 0L

    private lateinit var etMessage: EditText
    private lateinit var ivSend: ImageView
    private var replyingTo: Message? = null
    private var editing: Message? = null
    private var cameraPhoto: Uri? = null

    private val handler = Handler(Looper.getMainLooper())
    private val poll = object : Runnable {
        override fun run() {
            ChatStore.refreshMessages(otherUid, tag = this@ChatActivity)
            handler.postDelayed(this, POLL_MS)
        }
    }

    // Screenshots of this chat: a system message (which also sends them a push notification)
    private val screenshots = ScreenshotWatcher(this) {
        ChatStore.send(me, otherUid, ChatStore.TYPE_SYSTEM, ChatStore.SYSTEM_SCREENSHOT)
    }

    // Which kind of call is waiting for the permission answer
    private var pendingVideoCall = false
    private val askCallPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasCallPermissions(pendingVideoCall)) placeCall(pendingVideoCall)
        else Toast.makeText(this, R.string.call_need_permissions, Toast.LENGTH_SHORT).show()
    }

    // Gallery: a photo or a video
    private val pickMedia = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        val isVideo = contentResolver.getType(uri)?.startsWith("video") == true
        sendMedia(if (isVideo) ChatStore.TYPE_VIDEO else ChatStore.TYPE_IMAGE, uri)
    }

    // "More": any file (PDF, document, …)
    private val pickFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) sendMedia(ChatStore.TYPE_FILE, uri)
    }

    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = cameraPhoto
        if (saved && uri != null) sendMedia(ChatStore.TYPE_IMAGE, uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_chat)
        // ime() too, so the message bar moves up above the keyboard
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val myId = Account.userId
        val uid = intent.getStringExtra(EXTRA_UID)
        if (myId == null || uid == null || uid == myId) {
            finish()
            return
        }
        me = myId
        otherUid = uid
        chatId = ChatStore.chatId(me, otherUid)

        // Back arrow: return to Chats (or wherever we came from)
        findViewById<View>(R.id.iv_chat_back).setOnClickListener { finish() }

        // Phone / video icons: start a call (microphone, and camera for video, are asked for first)
        findViewById<View>(R.id.iv_chat_call).setOnClickListener { startCall(video = false) }
        findViewById<View>(R.id.iv_chat_video).setOnClickListener { startCall(video = true) }
        // Info: their profile
        findViewById<View>(R.id.iv_chat_info).setOnClickListener {
            val profile = Intent(this, OtherProfileActivity::class.java)
            profile.putExtra(OtherProfileActivity.EXTRA_UID, otherUid)
            startActivity(profile)
        }

        // Intro first, then the messages. Layout manager set BEFORE inflating the intro with the list as parent.
        list = findViewById(R.id.rv_chat)
        val layoutManager = LinearLayoutManager(this)
        layoutManager.stackFromEnd = true
        list.layoutManager = layoutManager
        intro = layoutInflater.inflate(R.layout.item_chat_intro, list, false)
        adapter = MessageAdapter(
            rows, me,
            other = { other },
            otherUid = otherUid,
            onLongPress = { message -> showOptions(message) },
            onOpenPost = { postId ->
                val comments = Intent(this, CommentsActivity::class.java)
                comments.putExtra(Post.EXTRA_POST_ID, postId)
                startActivity(comments)
            },
            onOpenMedia = { message -> openMedia(message) }
        )
        list.adapter = ConcatAdapter(SingleViewAdapter(intro), adapter)

        setUpMessageBar()

        // The saved chat at once, then whenever it changes (new messages, sent, synced)
        showThem()
        showSaved()
        Changes.listen(this, Changes.MESSAGES) {
            showThem()
            showSaved()
        }
    }

    // Name, pictures, and "Active now" / "Active 5m ago" (refreshed with every poll)
    private fun showThem() {
        val person = LocalDb.user(otherUid) ?: return
        other = person
        val name = person.name
        val color = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(otherUid)))

        findViewById<TextView>(R.id.tv_chat_header_name).text = name
        val headerAvatar = findViewById<TextView>(R.id.tv_chat_header_avatar)
        headerAvatar.text = Session.initialsOf(name)
        headerAvatar.backgroundTintList = color
        Media.showAvatar(findViewById(R.id.iv_chat_header_avatar), person.photo)

        intro.findViewById<TextView>(R.id.tv_chat_intro_name).text = name
        val introAvatar = intro.findViewById<TextView>(R.id.tv_chat_intro_avatar)
        introAvatar.text = Session.initialsOf(name)
        introAvatar.backgroundTintList = color
        Media.showAvatar(intro.findViewById(R.id.iv_chat_intro_avatar), person.photo)
        intro.findViewById<TextView>(R.id.tv_chat_intro_sub).setText(R.string.chat_intro_friends)

        findViewById<View>(R.id.v_chat_header_online).visibility = if (person.online) View.VISIBLE else View.GONE
        findViewById<TextView>(R.id.tv_chat_header_status).text = when {
            person.online -> getString(R.string.chat_active_now)
            person.lastSeen > 0 -> getString(R.string.chat_active_ago, TimeAgo.short(this, person.lastSeen))
            else -> ""
        }
    }

    private fun showSaved() {
        messages = LocalDb.messages(chatId)
        theirLastRead = LocalDb.chats().firstOrNull { it.chatId == chatId }?.theirLastRead ?: 0L
        showMessages()
        // New messages from them while you're looking at the chat count as read
        val newestTheirs = messages.lastOrNull { it.senderUid != me }?.timestamp ?: 0L
        if (onScreen && newestTheirs > readUpTo) {
            readUpTo = newestTheirs
            ChatStore.markRead(otherUid)
        }
    }

    // Builds the rows: time dividers, their picture on the last of a group, reply quotes and the seen dot
    private fun showMessages() {
        val byId = messages.associateBy { it.id }
        val theirName = other?.name?.substringBefore(" ") ?: ""
        // Your newest message they've read gets the seen dot
        val seenId = messages.lastOrNull { it.senderUid == me && it.timestamp <= theirLastRead }?.id

        rows.clear()
        messages.forEachIndexed { i, message ->
            val previous = messages.getOrNull(i - 1)
            val next = messages.getOrNull(i + 1)
            val dayLabel = if (previous == null || message.timestamp - previous.timestamp > GAP) dayLabel(message.timestamp) else null
            val showAvatar = message.senderUid != me && (next == null || next.senderUid != message.senderUid)
            val answered = message.replyTo?.let { byId[it] }
            val quote = answered?.let { previewOf(it) }
            val quoteLabel = answered?.let {
                when {
                    message.senderUid == me && it.senderUid == me -> getString(R.string.chat_you_replied_yourself)
                    message.senderUid == me -> getString(R.string.chat_you_replied_to, theirName)
                    it.senderUid == me -> getString(R.string.chat_they_replied_to_you, theirName)
                    else -> getString(R.string.chat_they_replied_themselves, theirName)
                }
            }
            rows.add(MessageAdapter.Row(message, dayLabel, showAvatar, quote, quoteLabel, message.id == seenId))
        }
        val wasAtBottom = !list.canScrollVertically(1)
        adapter.notifyDataSetChanged()
        // Stay at the newest message unless you scrolled up to read older ones
        if (wasAtBottom || rows.size <= 1) list.scrollToPosition(rows.size)
    }

    // "TODAY 4:49 PM" or "12 OCT 4:49 PM"
    private fun dayLabel(time: Long): String {
        val clock = SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(time))
        return if (DateUtils.isToday(time)) {
            getString(R.string.chat_day_today, clock)
        } else {
            SimpleDateFormat("d MMM h:mm a", Locale.getDefault()).format(Date(time)).uppercase()
        }
    }

    private fun previewOf(message: Message): String =
        if (message.deleted) getString(R.string.chat_deleted)
        else ChatListAdapter.previewOf(this, message.type, message.text)

    private fun setUpMessageBar() {
        etMessage = findViewById(R.id.et_chat_message)
        ivSend = findViewById(R.id.iv_chat_like)

        // Like button turns into a send arrow while there's text
        etMessage.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                ivSend.setImageResource(if (s.isNullOrBlank()) R.drawable.ic_like else R.drawable.ic_send)
            }
        })
        ivSend.setOnClickListener { send() }

        findViewById<View>(R.id.iv_chat_gallery).setOnClickListener {
            pickMedia.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }
        findViewById<View>(R.id.iv_chat_camera).setOnClickListener { openCamera() }
        findViewById<View>(R.id.iv_chat_more).setOnClickListener { pickFile.launch(arrayOf("*/*")) }
        findViewById<View>(R.id.iv_chat_mic).setOnClickListener {
            Toast.makeText(this, R.string.create_option_unavailable, Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.iv_chat_emoji).setOnClickListener { showKeyboard() }
        findViewById<View>(R.id.iv_chat_replying_cancel).setOnClickListener { clearReplyAndEdit() }
    }

    // Send: saves an edit, or sends the text (as a reply when replying), or a 👍 when the box is empty
    private fun send() {
        val text = etMessage.text.toString().trim()
        val editingMessage = editing
        if (editingMessage != null) {
            if (text.isEmpty()) return
            // The 5 minutes may have run out while typing
            if (ChatStore.canChange(editingMessage, me)) {
                ChatStore.edit(otherUid, editingMessage, text, editingMessage.id == messages.lastOrNull()?.id)
            } else {
                Toast.makeText(this, R.string.chat_too_late, Toast.LENGTH_SHORT).show()
            }
            etMessage.text.clear()
            clearReplyAndEdit()
            return
        }
        ChatStore.send(me, otherUid, ChatStore.TYPE_TEXT, text.ifEmpty { getString(R.string.chat_thumbs_up) },
            replyTo = replyingTo?.id)
        etMessage.text.clear()
        clearReplyAndEdit()
        list.scrollToPosition(rows.size)
    }

    private fun openCamera() {
        val folder = File(cacheDir, "camera").apply { mkdirs() }
        val file = File(folder, "chat_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        cameraPhoto = uri
        takePhoto.launch(uri)
    }

    // Copies the photo / video / file for the upload queue, then it shows in the chat as "Sending…"
    private fun sendMedia(type: String, uri: Uri) {
        val replyTo = replyingTo?.id
        clearReplyAndEdit()
        ChatStore.sendMedia(this, me, otherUid, type, uri, replyTo) { error ->
            if (error != null) Toast.makeText(this, error, Toast.LENGTH_LONG).show()
            else list.scrollToPosition(rows.size)
        }
    }

    // A photo, video or file: opened in the phone's viewer / player (from the server, or the phone if not sent yet)
    private fun openMedia(message: Message) {
        val path = message.media ?: return
        val name = message.mediaName ?: path
        val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(name.substringAfterLast('.', "").lowercase())
            ?: when (message.type) {
                ChatStore.TYPE_IMAGE -> "image/jpeg"
                ChatStore.TYPE_VIDEO -> "video/mp4"
                else -> "*/*"
            }
        val uri = if (path.startsWith("/")) {
            FileProvider.getUriForFile(this, "$packageName.fileprovider", File(path))
        } else {
            Uri.parse(Api.mediaUrl(path))
        }
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(view)
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(this, R.string.chat_no_app_to_open, Toast.LENGTH_SHORT).show()
        } catch (e: IllegalArgumentException) {
            Toast.makeText(this, R.string.chat_no_app_to_open, Toast.LENGTH_SHORT).show()
        }
    }

    private fun callPermissions(video: Boolean): Array<String> =
        if (video) arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)
        else arrayOf(Manifest.permission.RECORD_AUDIO)

    private fun hasCallPermissions(video: Boolean) = callPermissions(video).all {
        ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED
    }

    private fun startCall(video: Boolean) {
        pendingVideoCall = video
        if (hasCallPermissions(video)) placeCall(video) else askCallPermissions.launch(callPermissions(video))
    }

    // Creates the call on the server (it rings on their side), then opens the call screen
    private var placingCall = false

    private fun placeCall(video: Boolean) {
        if (placingCall) return
        placingCall = true
        CallStore.start(me, otherUid, video, tag = this) { call ->
            placingCall = false
            if (call == null) {
                Toast.makeText(this, R.string.call_failed, Toast.LENGTH_SHORT).show()
                return@start
            }
            val screen = if (video) VideoCallActivity::class.java else VoiceCallActivity::class.java
            val intent = Intent(this, screen)
            intent.putExtra(VoiceCallActivity.EXTRA_CALL_ID, call.id)
            startActivity(intent)
        }
    }

    // Long press: Reply, Heart, Copy, and Edit / Delete for your own messages in their first 5 minutes
    private fun showOptions(message: Message) {
        if (message.deleted || message.failed || message.type == ChatStore.TYPE_SYSTEM || message.type == ChatStore.TYPE_CALL) return
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        labels.add(getString(R.string.action_reply)); actions.add { startReply(message) }
        labels.add(getString(if (me in message.hearts) R.string.chat_remove_heart else R.string.chat_heart))
        actions.add { ChatStore.toggleHeart(message, me) }
        if (message.type == ChatStore.TYPE_TEXT) {
            labels.add(getString(R.string.chat_copy)); actions.add { copy(message.text) }
        }
        if (ChatStore.canChange(message, me)) {
            if (message.type == ChatStore.TYPE_TEXT) {
                labels.add(getString(R.string.chat_edit)); actions.add { startEdit(message) }
            }
            labels.add(getString(R.string.delete)); actions.add { confirmDelete(message) }
        }
        AlertDialog.Builder(this)
            .setItems(labels.toTypedArray()) { _, which -> actions[which]() }
            .show()
    }

    private fun startReply(message: Message) {
        editing = null
        replyingTo = message
        val title = if (message.senderUid == me) getString(R.string.chat_replying_yourself)
        else getString(R.string.chat_replying_to, other?.name ?: "")
        showBar(title, previewOf(message))
        showKeyboard()
    }

    private fun startEdit(message: Message) {
        replyingTo = null
        editing = message
        showBar(getString(R.string.chat_editing), message.text)
        etMessage.setText(message.text)
        etMessage.setSelection(etMessage.text.length)
        showKeyboard()
    }

    private fun confirmDelete(message: Message) {
        AlertDialog.Builder(this)
            .setTitle(R.string.chat_delete_title)
            .setPositiveButton(R.string.delete) { _, _ ->
                if (ChatStore.canChange(message, me)) {
                    ChatStore.delete(otherUid, message, message.id == messages.lastOrNull()?.id)
                } else {
                    Toast.makeText(this, R.string.chat_too_late, Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showBar(title: String, text: String) {
        findViewById<TextView>(R.id.tv_chat_replying_title).text = title
        findViewById<TextView>(R.id.tv_chat_replying_text).text = text
        findViewById<View>(R.id.ll_chat_replying).visibility = View.VISIBLE
    }

    private fun clearReplyAndEdit() {
        if (editing != null) etMessage.text.clear()
        replyingTo = null
        editing = null
        findViewById<View>(R.id.ll_chat_replying).visibility = View.GONE
    }

    private fun copy(text: String) {
        val clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.setPrimaryClip(ClipData.newPlainText("message", text))
        Toast.makeText(this, R.string.chat_copied, Toast.LENGTH_SHORT).show()
    }

    private fun showKeyboard() {
        etMessage.requestFocus()
        WindowCompat.getInsetsController(window, etMessage).show(WindowInsetsCompat.Type.ime())
    }

    // Watch for screenshots only while the chat is on screen
    override fun onStart() {
        super.onStart()
        if (::chatId.isInitialized) screenshots.start()
    }

    override fun onStop() {
        super.onStop()
        if (::chatId.isInitialized) screenshots.stop()
    }

    // Opening the chat (and every new message while it's open) marks it read
    override fun onResume() {
        super.onResume()
        onScreen = true
        if (!::chatId.isInitialized) return
        openChatId = chatId
        readUpTo = messages.lastOrNull { it.senderUid != me }?.timestamp ?: 0L
        ChatStore.markRead(otherUid)
        handler.removeCallbacks(poll)
        handler.post(poll)
        // Clear this chat's notification if it's still showing
        NotificationManagerCompat.from(this).cancel(chatId.hashCode())
    }

    override fun onPause() {
        super.onPause()
        onScreen = false
        openChatId = null
        handler.removeCallbacks(poll)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(poll)
        Api.cancel(this)
    }
}
