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

/*
  Rows of Chats (item_chat_row): picture with the green online dot, name, "You: last message · 2m",
  and the teal dot + bold text while there are unread messages.
 */
class ChatListAdapter(
    private val rows: List<Row>,
    private val me: String,
    private val personOf: (String) -> Person?,
    private val isOnline: (String) -> Boolean,
    private val onOpen: (String) -> Unit
) : RecyclerView.Adapter<ChatListAdapter.ViewHolder>() {

    // One conversation (chats/list.php, saved in SQLite)
    data class Row(
        val chatId: String,
        val otherUid: String,
        val lastMessage: String,
        val lastType: String,
        val lastSender: String,
        val lastTime: Long,
        val unread: Int,
        val theirLastRead: Long = 0L
    )

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvAvatar: TextView = view.findViewById(R.id.tv_chat_row_avatar)
        val ivAvatar: ImageView = view.findViewById(R.id.iv_chat_row_avatar)
        val vOnline: View = view.findViewById(R.id.v_chat_row_online)
        val tvName: TextView = view.findViewById(R.id.tv_chat_row_name)
        val tvMessage: TextView = view.findViewById(R.id.tv_chat_row_message)
        val vUnread: View = view.findViewById(R.id.v_chat_row_unread)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_chat_row, parent, false))

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val row = rows[position]
        val context = holder.itemView.context
        val person = personOf(row.otherUid)
        val name = person?.name ?: ""

        holder.tvName.text = name
        holder.tvAvatar.text = Session.initialsOf(name)
        holder.tvAvatar.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(row.otherUid)))
        Media.showAvatar(holder.ivAvatar, person?.photo)
        holder.vOnline.visibility = if (isOnline(row.otherUid)) View.VISIBLE else View.GONE

        // "You: See you there · 1h"
        val preview = previewOf(context, row.lastType, row.lastMessage)
        val text = if (row.lastSender == me) context.getString(R.string.chats_you_prefix, preview) else preview
        holder.tvMessage.text = context.getString(R.string.chats_message_time, text, TimeAgo.short(context, row.lastTime))

        val unread = row.unread > 0
        holder.vUnread.visibility = if (unread) View.VISIBLE else View.GONE
        holder.tvMessage.setTypeface(null, if (unread) Typeface.BOLD else Typeface.NORMAL)
        holder.tvMessage.setTextColor(ContextCompat.getColor(context, if (unread) R.color.text_primary else R.color.text_secondary))

        holder.itemView.setOnClickListener { onOpen(row.otherUid) }
    }

    companion object {
        // What a message looks like in a one-line preview
        fun previewOf(context: android.content.Context, type: String, text: String): String = when (type) {
            ChatStore.TYPE_IMAGE -> context.getString(R.string.chat_preview_photo)
            ChatStore.TYPE_VIDEO -> context.getString(R.string.chat_preview_video)
            ChatStore.TYPE_FILE -> context.getString(R.string.chat_preview_file, text)
            ChatStore.TYPE_POST -> context.getString(R.string.chat_preview_post)
            ChatStore.TYPE_CALL -> CallStore.describe(context, text)
            ChatStore.TYPE_SYSTEM ->
                if (text == ChatStore.SYSTEM_SCREENSHOT) context.getString(R.string.chat_preview_screenshot) else text
            "deleted" -> context.getString(R.string.chat_deleted)
            else -> text
        }
    }
}
