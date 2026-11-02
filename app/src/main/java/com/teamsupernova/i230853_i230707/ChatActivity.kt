package com.teamsupernova.i230853_i230707

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.View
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
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.Query
import com.google.firebase.database.ValueEventListener
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
  SCREEN 21 · Chat
  A live conversation: text, photos and shared posts. Long-press a message to reply, heart it, copy it,
  or (your own, within 5 minutes) edit or delete it. Header shows "Active now" / last seen.
  Taking a screenshot here adds "Anas took a screenshot" to the chat and notifies the other person.
  The phone and video icons start Agora calls; finished calls show up here as "Voice call · 02:31".
  Opened from Chats, Other profile, a story reply or Share.
 */
class ChatActivity : AppCompatActivity() {

    companion object {
        // The person this chat is with
        const val EXTRA_UID = "extra_uid"
        private const val PAGE = 300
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

    private lateinit var etMessage: EditText
    private lateinit var ivSend: ImageView
    private var replyingTo: Message? = null
    private var editing: Message? = null
    private var cameraPhoto: Uri? = null

    private val listeners = mutableListOf<Pair<Query, ValueEventListener>>()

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

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) sendPhoto(uri)
    }

    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { saved ->
        val uri = cameraPhoto
        if (saved && uri != null) sendPhoto(uri)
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

        val user = FirebaseAuth.getInstance().currentUser
        val uid = intent.getStringExtra(EXTRA_UID)
        if (user == null || uid == null || uid == user.uid) {
            finish()
            return
        }
        me = user.uid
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
            rows, chatId, me,
            other = { other },
            otherUid = otherUid,
            onLongPress = { message -> showOptions(message) },
            onOpenPost = { postId ->
                val comments = Intent(this, CommentsActivity::class.java)
                comments.putExtra(Post.EXTRA_POST_ID, postId)
                startActivity(comments)
            }
        )
        list.adapter = ConcatAdapter(SingleViewAdapter(intro), adapter)

        setUpMessageBar()
        listenToThem()

        // Messages, live (the newest PAGE)
        listen(ChatStore.messages(chatId).orderByKey().limitToLast(PAGE)) { snapshot ->
            messages = snapshot.children.mapNotNull { Message.from(it) }
            showMessages()
            if (onScreen) ChatStore.markRead(me, chatId)
        }

        // When they last read the chat: puts the seen dot under your messages
        listen(ChatStore.userChats(otherUid).child(chatId).child("lastRead")) { snapshot ->
            theirLastRead = snapshot.getValue(Long::class.java) ?: 0L
            showMessages()
        }
    }

    // Name, pictures, and "Active now" / "Active 5m ago", live
    private fun listenToThem() {
        listen(Session.usersRef().child(otherUid)) { snapshot ->
            if (!snapshot.exists()) return@listen
            other = Person.from(snapshot)
            val name = Session.displayName(snapshot)
            val photo = snapshot.child("photo").getValue(String::class.java)
            val color = ColorStateList.valueOf(ContextCompat.getColor(this, Session.avatarColor(otherUid)))

            findViewById<TextView>(R.id.tv_chat_header_name).text = name
            val headerAvatar = findViewById<TextView>(R.id.tv_chat_header_avatar)
            headerAvatar.text = Session.initialsOf(name)
            headerAvatar.backgroundTintList = color
            ImageUtils.showPhoto(findViewById(R.id.iv_chat_header_avatar), photo)

            intro.findViewById<TextView>(R.id.tv_chat_intro_name).text = name
            val introAvatar = intro.findViewById<TextView>(R.id.tv_chat_intro_avatar)
            introAvatar.text = Session.initialsOf(name)
            introAvatar.backgroundTintList = color
            ImageUtils.showPhoto(intro.findViewById(R.id.iv_chat_intro_avatar), photo)
            intro.findViewById<TextView>(R.id.tv_chat_intro_sub).setText(R.string.chat_intro_friends)

            val online = snapshot.child("online").getValue(Boolean::class.java) == true
            val lastSeen = snapshot.child("lastSeen").getValue(Long::class.java)
            findViewById<View>(R.id.v_chat_header_online).visibility = if (online) View.VISIBLE else View.GONE
            findViewById<TextView>(R.id.tv_chat_header_status).text = when {
                online -> getString(R.string.chat_active_now)
                lastSeen != null -> getString(R.string.chat_active_ago, TimeAgo.short(this, lastSeen))
                else -> ""
            }
            adapter.notifyDataSetChanged()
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
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        findViewById<View>(R.id.iv_chat_camera).setOnClickListener { openCamera() }
        findViewById<View>(R.id.iv_chat_more).setOnClickListener {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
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
                ChatStore.edit(me, otherUid, editingMessage, text, editingMessage.id == messages.lastOrNull()?.id)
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

    // Shrinks the photo on a background thread, then sends it
    private fun sendPhoto(uri: Uri) {
        val replyTo = replyingTo?.id
        clearReplyAndEdit()
        Toast.makeText(this, R.string.chat_sending_photo, Toast.LENGTH_SHORT).show()
        Thread {
            val image = ImageUtils.encode(this, uri, 1080, square = false, quality = 70)
            runOnUiThread {
                if (image == null) {
                    Toast.makeText(this, R.string.comment_failed, Toast.LENGTH_SHORT).show()
                } else {
                    ChatStore.send(me, otherUid, ChatStore.TYPE_IMAGE, image = image, replyTo = replyTo)
                }
            }
        }.start()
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

    // Creates the call (it rings on their side) and opens the call screen
    private fun placeCall(video: Boolean) {
        val callId = CallStore.start(this, me, otherUid, video) ?: return
        val screen = if (video) VideoCallActivity::class.java else VoiceCallActivity::class.java
        val call = Intent(this, screen)
        call.putExtra(VoiceCallActivity.EXTRA_CALL_ID, callId)
        startActivity(call)
    }

    // Long press: Reply, Heart, Copy, and Edit / Delete for your own messages in their first 5 minutes
    private fun showOptions(message: Message) {
        if (message.deleted || message.type == ChatStore.TYPE_SYSTEM || message.type == ChatStore.TYPE_CALL) return
        val labels = mutableListOf<String>()
        val actions = mutableListOf<() -> Unit>()
        labels.add(getString(R.string.action_reply)); actions.add { startReply(message) }
        labels.add(getString(if (me in message.hearts) R.string.chat_remove_heart else R.string.chat_heart))
        actions.add { ChatStore.toggleHeart(chatId, message, me) }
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
                    ChatStore.delete(me, otherUid, message, message.id == messages.lastOrNull()?.id)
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
        ChatStore.markRead(me, chatId)
        // Clear this chat's notification if it's still showing
        NotificationManagerCompat.from(this).cancel(chatId.hashCode())
    }

    override fun onPause() {
        super.onPause()
        onScreen = false
        openChatId = null
    }

    // Adds a live listener and remembers it so it can be removed later
    private fun listen(query: Query, onChange: (DataSnapshot) -> Unit) {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) = onChange(snapshot)
            override fun onCancelled(error: DatabaseError) {}
        }
        query.addValueEventListener(listener)
        listeners.add(query to listener)
    }

    override fun onDestroy() {
        super.onDestroy()
        for ((query, listener) in listeners) query.removeEventListener(listener)
    }
}
