package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.text.format.Formatter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

/*
  Messages of a Chat: yours on the right (item_message_out), theirs on the left (item_message_in),
  app notes in the middle (item_message_system). Shows replies, photos, videos, files, shared posts, hearts,
  "Edited", "Sending…" / "Not sent" and seen. Photos and videos come from our server (or the phone while uploading).
 */
class MessageAdapter(
    private val rows: List<Row>,
    private val me: String,
    private val other: () -> Person?,
    private val otherUid: String,
    private val onLongPress: (Message) -> Unit,
    private val onOpenPost: (String) -> Unit,
    private val onOpenMedia: (Message) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    data class Row(
        val message: Message,
        val dayLabel: String?,      // time divider above it, or null
        val showAvatar: Boolean,    // their picture next to the last message of a group
        val quote: String?,         // text of the message it answers
        val quoteLabel: String?,    // "You replied to Aisha"
        val seen: Boolean           // seen dot under your last read message
    )

    companion object {
        private const val TYPE_IN = 0
        private const val TYPE_OUT = 1
        private const val TYPE_SYSTEM = 2
    }

    class SystemHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvText: TextView = view.findViewById(R.id.tv_msg_system)
    }

    class MessageHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvDay: TextView = view.findViewById(R.id.tv_msg_day)
        val tvRepliedLabel: TextView = view.findViewById(R.id.tv_msg_replied_label)
        val tvQuote: TextView = view.findViewById(R.id.tv_msg_quote)
        val llContent: View = view.findViewById(R.id.ll_msg_content)
        val tvText: TextView = view.findViewById(R.id.tv_msg_text)
        val flMedia: View = view.findViewById(R.id.fl_msg_media)
        val ivPhoto: ImageView = view.findViewById(R.id.iv_msg_photo)
        val ivPlay: View = view.findViewById(R.id.iv_msg_play)
        val llFile: View = view.findViewById(R.id.ll_msg_file)
        val tvFileName: TextView = view.findViewById(R.id.tv_msg_file_name)
        val tvFileSize: TextView = view.findViewById(R.id.tv_msg_file_size)
        val llPost: View = view.findViewById(R.id.ll_msg_post)
        val ivPostPhoto: ImageView = view.findViewById(R.id.iv_msg_post_photo)
        val tvPostAuthor: TextView = view.findViewById(R.id.tv_msg_post_author)
        val tvPostText: TextView = view.findViewById(R.id.tv_msg_post_text)
        val rlHeart: View = view.findViewById(R.id.rl_msg_heart)
        val tvEdited: TextView = view.findViewById(R.id.tv_msg_edited)
        // Only on your messages
        val vSeen: View? = view.findViewById(R.id.v_msg_seen)
        // Only on theirs
        val rlAvatar: View? = view.findViewById(R.id.rl_msg_avatar)
        val tvAvatar: TextView? = view.findViewById(R.id.tv_msg_avatar)
        val ivAvatar: ImageView? = view.findViewById(R.id.iv_msg_avatar)
    }

    override fun getItemViewType(position: Int): Int {
        val message = rows[position].message
        return when {
            message.type == ChatStore.TYPE_SYSTEM || message.type == ChatStore.TYPE_CALL -> TYPE_SYSTEM
            message.senderUid == me -> TYPE_OUT
            else -> TYPE_IN
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return when (viewType) {
            TYPE_SYSTEM -> SystemHolder(inflater.inflate(R.layout.item_message_system, parent, false))
            TYPE_OUT -> MessageHolder(inflater.inflate(R.layout.item_message_out, parent, false))
            else -> MessageHolder(inflater.inflate(R.layout.item_message_in, parent, false))
        }
    }

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val row = rows[position]
        if (holder is SystemHolder) {
            holder.tvText.text = systemText(holder.itemView.context, row.message)
            return
        }
        bind(holder as MessageHolder, row)
    }

    // "You took a screenshot" / "Aisha took a screenshot"
    private fun systemText(context: android.content.Context, message: Message): String = when {
        message.type == ChatStore.TYPE_CALL -> CallStore.describe(context, message.text)
        message.text != ChatStore.SYSTEM_SCREENSHOT -> message.text
        message.senderUid == me -> context.getString(R.string.chat_you_screenshot)
        else -> context.getString(R.string.chat_they_screenshot, other()?.name?.substringBefore(" ") ?: "")
    }

    private fun bind(holder: MessageHolder, row: Row) {
        val message = row.message
        val context = holder.itemView.context

        holder.tvDay.text = row.dayLabel
        holder.tvDay.visibility = if (row.dayLabel == null) View.GONE else View.VISIBLE

        // Reply: label + the quoted message on top
        holder.tvRepliedLabel.text = row.quoteLabel
        holder.tvRepliedLabel.visibility = if (row.quote == null) View.GONE else View.VISIBLE
        holder.tvQuote.text = row.quote
        holder.tvQuote.visibility = if (row.quote == null) View.GONE else View.VISIBLE

        // Body: deleted, text, photo, video, file or shared post
        holder.tvText.visibility = View.GONE
        holder.flMedia.visibility = View.GONE
        holder.llFile.visibility = View.GONE
        holder.llPost.visibility = View.GONE
        holder.tvText.setTypeface(null, Typeface.NORMAL)
        holder.flMedia.setOnClickListener(null)
        holder.llFile.setOnClickListener(null)
        when {
            message.deleted -> {
                holder.tvText.visibility = View.VISIBLE
                holder.tvText.setText(R.string.chat_deleted)
                holder.tvText.setTypeface(null, Typeface.ITALIC)
            }
            message.type == ChatStore.TYPE_IMAGE || message.type == ChatStore.TYPE_VIDEO -> {
                val isVideo = message.type == ChatStore.TYPE_VIDEO
                holder.flMedia.visibility = View.VISIBLE
                holder.ivPlay.visibility = if (isVideo) View.VISIBLE else View.GONE
                Media.load(holder.ivPhoto, if (isVideo) message.thumb else message.media)
                holder.flMedia.setOnClickListener { onOpenMedia(message) }
            }
            message.type == ChatStore.TYPE_FILE -> {
                holder.llFile.visibility = View.VISIBLE
                holder.tvFileName.text = message.mediaName ?: context.getString(R.string.chat_file)
                holder.tvFileSize.text = message.mediaSize?.let { Formatter.formatShortFileSize(context, it) } ?: ""
                holder.llFile.setOnClickListener { onOpenMedia(message) }
            }
            message.type == ChatStore.TYPE_POST && message.postId != null -> bindPost(holder, message)
            else -> {
                holder.tvText.visibility = View.VISIBLE
                holder.tvText.text = message.text
            }
        }

        holder.rlHeart.visibility = if (message.hearts.isEmpty()) View.GONE else View.VISIBLE
        // Under the bubble: "Not sent" (the server refused it), "Sending…" (waiting for the connection) or "Edited"
        val note = when {
            message.failed -> context.getString(R.string.chat_not_sent)
            message.pending && message.senderUid == me -> context.getString(R.string.chat_sending)
            message.edited && !message.deleted -> context.getString(R.string.chat_edited)
            else -> null
        }
        holder.tvEdited.text = note
        holder.tvEdited.visibility = if (note == null) View.GONE else View.VISIBLE
        holder.llContent.alpha = if (message.pending && message.senderUid == me) 0.7f else 1f
        holder.vSeen?.visibility = if (row.seen) View.VISIBLE else View.GONE
        holder.vSeen?.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(otherUid)))

        // Their small picture: INVISIBLE keeps the bubbles lined up
        holder.rlAvatar?.visibility = if (row.showAvatar) View.VISIBLE else View.INVISIBLE
        if (row.showAvatar) {
            val person = other()
            holder.tvAvatar?.text = Session.initialsOf(person?.name ?: "")
            holder.tvAvatar?.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(otherUid)))
            holder.ivAvatar?.let { Media.showAvatar(it, person?.photo) }
        }

        holder.llContent.setOnLongClickListener {
            onLongPress(message)
            true
        }
    }

    // Shared post card: its author, text and first photo come with the message (no card = the post was deleted)
    private fun bindPost(holder: MessageHolder, message: Message) {
        val postId = message.postId ?: return
        holder.llPost.visibility = View.VISIBLE
        val post = message.post
        if (post == null) {
            holder.llPost.setOnClickListener(null)
            holder.ivPostPhoto.visibility = View.GONE
            holder.tvPostAuthor.setText(R.string.post_unavailable)
            holder.tvPostText.text = ""
            holder.tvPostText.visibility = View.GONE
            return
        }
        holder.llPost.setOnClickListener { onOpenPost(postId) }
        holder.tvPostAuthor.text = post.optString("author_name")
        val text = post.optString("text")
        holder.tvPostText.text = text
        holder.tvPostText.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        val image = post.stringOrNull("image")
        holder.ivPostPhoto.visibility = if (image == null) View.GONE else View.VISIBLE
        Media.load(holder.ivPostPhoto, image)
    }
}
