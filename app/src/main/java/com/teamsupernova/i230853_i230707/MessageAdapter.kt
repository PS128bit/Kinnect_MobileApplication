package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener

/*
  Messages of a Chat: yours on the right (item_message_out), theirs on the left (item_message_in),
  app notes in the middle (item_message_system). Shows replies, photos, shared posts, hearts, "Edited" and seen.
 */
class MessageAdapter(
    private val rows: List<Row>,
    private val chatId: String,
    private val me: String,
    private val other: () -> Person?,
    private val otherUid: String,
    private val onLongPress: (Message) -> Unit,
    private val onOpenPost: (String) -> Unit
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

    // Shared posts already loaded (null = deleted)
    private val posts = mutableMapOf<String, Post?>()
    private val postAuthors = mutableMapOf<String, String>()

    class SystemHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvText: TextView = view.findViewById(R.id.tv_msg_system)
    }

    class MessageHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvDay: TextView = view.findViewById(R.id.tv_msg_day)
        val tvRepliedLabel: TextView = view.findViewById(R.id.tv_msg_replied_label)
        val tvQuote: TextView = view.findViewById(R.id.tv_msg_quote)
        val llContent: View = view.findViewById(R.id.ll_msg_content)
        val tvText: TextView = view.findViewById(R.id.tv_msg_text)
        val ivPhoto: ImageView = view.findViewById(R.id.iv_msg_photo)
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
        var boundId: String? = null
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
        holder.boundId = message.id

        holder.tvDay.text = row.dayLabel
        holder.tvDay.visibility = if (row.dayLabel == null) View.GONE else View.VISIBLE

        // Reply: label + the quoted message on top
        holder.tvRepliedLabel.text = row.quoteLabel
        holder.tvRepliedLabel.visibility = if (row.quote == null) View.GONE else View.VISIBLE
        holder.tvQuote.text = row.quote
        holder.tvQuote.visibility = if (row.quote == null) View.GONE else View.VISIBLE

        // Body: deleted, text, photo or shared post
        holder.tvText.visibility = View.GONE
        holder.ivPhoto.visibility = View.GONE
        holder.llPost.visibility = View.GONE
        holder.tvText.setTypeface(null, Typeface.NORMAL)
        when {
            message.deleted -> {
                holder.tvText.visibility = View.VISIBLE
                holder.tvText.setText(R.string.chat_deleted)
                holder.tvText.setTypeface(null, Typeface.ITALIC)
            }
            message.type == ChatStore.TYPE_IMAGE -> {
                holder.ivPhoto.visibility = View.VISIBLE
                holder.ivPhoto.setImageDrawable(null)
                ChatStore.loadImage(chatId, message.id) { bitmap ->
                    if (holder.boundId == message.id) holder.ivPhoto.setImageBitmap(bitmap)
                }
            }
            message.type == ChatStore.TYPE_POST && message.postId != null -> bindPost(holder, message.postId)
            else -> {
                holder.tvText.visibility = View.VISIBLE
                holder.tvText.text = message.text
            }
        }

        holder.rlHeart.visibility = if (message.hearts.isEmpty()) View.GONE else View.VISIBLE
        holder.tvEdited.visibility = if (message.edited && !message.deleted) View.VISIBLE else View.GONE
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
            holder.ivAvatar?.let { ImageUtils.showPhoto(it, person?.photo) }
        }

        holder.llContent.setOnLongClickListener {
            onLongPress(message)
            true
        }
    }

    // Shared post card: loads the post (once), its author's name and first photo
    private fun bindPost(holder: MessageHolder, postId: String) {
        holder.llPost.visibility = View.VISIBLE
        holder.ivPostPhoto.setImageDrawable(null)
        holder.llPost.setOnClickListener { onOpenPost(postId) }
        if (postId in posts) {
            showPost(holder, postId)
            return
        }
        holder.tvPostAuthor.text = ""
        holder.tvPostText.text = ""
        FirebaseDatabase.getInstance().getReference("posts").child(postId)
            .addListenerForSingleValueEvent(object : ValueEventListener {
                override fun onDataChange(snapshot: DataSnapshot) {
                    val post = Post.from(snapshot)
                    posts[postId] = post
                    if (post == null) {
                        notifyDataSetChanged()
                        return
                    }
                    Session.usersRef().child(post.authorUid).addListenerForSingleValueEvent(object : ValueEventListener {
                        override fun onDataChange(snapshot: DataSnapshot) {
                            postAuthors[postId] = Session.displayName(snapshot)
                            notifyDataSetChanged()
                        }

                        override fun onCancelled(error: DatabaseError) {}
                    })
                }

                override fun onCancelled(error: DatabaseError) {}
            })
    }

    private fun showPost(holder: MessageHolder, postId: String) {
        val post = posts[postId]
        if (post == null) {
            holder.ivPostPhoto.visibility = View.GONE
            holder.tvPostAuthor.setText(R.string.post_unavailable)
            holder.tvPostText.text = ""
            return
        }
        holder.tvPostAuthor.text = postAuthors[postId] ?: ""
        holder.tvPostText.text = post.text
        holder.tvPostText.visibility = if (post.text.isEmpty()) View.GONE else View.VISIBLE
        holder.ivPostPhoto.visibility = if (post.imageCount > 0) View.VISIBLE else View.GONE
        if (post.imageCount > 0) {
            val boundId = holder.boundId
            PostImages.load(postId, 0, 540) { bitmap ->
                if (holder.boundId == boundId) holder.ivPostPhoto.setImageBitmap(bitmap)
            }
        }
    }
}
