package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.text.HtmlCompat
import androidx.recyclerview.widget.RecyclerView

/*
  ADAPTER · Notifications
  Two kinds of rows: section headings ("New", "Earlier") and notifications (item_notification).
 */
class NotificationAdapter(
    private val rows: List<Row>,
    private val isPendingRequest: (String) -> Boolean,
    private val onOpen: (Notice) -> Unit,
    private val onConfirm: (Notice) -> Unit,
    private val onDelete: (Notice) -> Unit,
    private val onMore: (Notice) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    // What the list holds: a heading, or a notification with the person who caused it
    sealed class Row {
        data class Header(val title: String) : Row()
        data class Item(val notice: Notice, val person: Person?, val isNew: Boolean) : Row()
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_ITEM = 1
    }

    class HeaderHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvTitle: TextView = view as TextView
    }

    class ItemHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvInitials: TextView = view.findViewById(R.id.tv_notif_initials)
        val ivPhoto: ImageView = view.findViewById(R.id.iv_notif_photo)
        val ivBadge: ImageView = view.findViewById(R.id.iv_notif_badge)
        val ivMore: ImageView = view.findViewById(R.id.iv_notif_more)
        val tvText: TextView = view.findViewById(R.id.tv_notif_text)
        val tvTime: TextView = view.findViewById(R.id.tv_notif_time)
        val llButtons: View = view.findViewById(R.id.ll_notif_buttons)
        val btnConfirm: Button = view.findViewById(R.id.btn_notif_confirm)
        val btnDelete: Button = view.findViewById(R.id.btn_notif_delete)
    }

    override fun getItemViewType(position: Int): Int =
        if (rows[position] is Row.Header) TYPE_HEADER else TYPE_ITEM

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderHolder(inflater.inflate(R.layout.item_notif_header, parent, false))
        } else {
            ItemHolder(inflater.inflate(R.layout.item_notification, parent, false))
        }
    }

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.Header -> (holder as HeaderHolder).tvTitle.text = row.title
            is Row.Item -> bindItem(holder as ItemHolder, row)
        }
    }

    private fun bindItem(holder: ItemHolder, row: Row.Item) {
        val context = holder.itemView.context
        val notice = row.notice
        val name = row.person?.name ?: context.getString(R.string.notif_someone)

        // Avatar
        holder.tvInitials.text = Session.initialsOf(name)
        holder.tvInitials.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(notice.fromUid)))
        ImageUtils.showPhoto(holder.ivPhoto, row.person?.photo)

        // Small badge on the avatar shows what kind of notification it is
        val (icon, badgeColor) = badgeFor(notice.type)
        holder.ivBadge.setImageResource(icon)
        holder.ivBadge.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, badgeColor))

        // Message with the name in bold
        val message = context.getString(messageFor(notice.type), TextUtils.htmlEncode(name))
        holder.tvText.text = HtmlCompat.fromHtml(message, HtmlCompat.FROM_HTML_MODE_LEGACY)

        // New: light-teal background and a bold teal time, as in the design
        holder.tvTime.text = TimeAgo.short(context, notice.timestamp)
        if (row.isNew) {
            holder.itemView.setBackgroundColor(ContextCompat.getColor(context, R.color.teal_light))
            holder.tvTime.setTextColor(ContextCompat.getColor(context, R.color.kinnect_teal))
            holder.tvTime.setTypeface(null, Typeface.BOLD)
        } else {
            holder.itemView.setBackgroundColor(Color.TRANSPARENT)
            holder.tvTime.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
            holder.tvTime.setTypeface(null, Typeface.NORMAL)
        }

        // Confirm / Delete only while that request is still waiting
        val pending = notice.type == NotificationStore.FRIEND_REQUEST && isPendingRequest(notice.fromUid)
        holder.llButtons.visibility = if (pending) View.VISIBLE else View.GONE

        holder.itemView.setOnClickListener { onOpen(notice) }
        holder.btnConfirm.setOnClickListener { onConfirm(notice) }
        holder.btnDelete.setOnClickListener { onDelete(notice) }
        holder.ivMore.setOnClickListener { onMore(notice) }
    }

    private fun messageFor(type: String): Int = when (type) {
        NotificationStore.FRIEND_REQUEST -> R.string.notif_friend_request
        NotificationStore.FRIEND_ACCEPTED -> R.string.notif_friend_accepted
        NotificationStore.REACTION -> R.string.notif_reaction
        NotificationStore.COMMENT -> R.string.notif_comment
        NotificationStore.REPLY -> R.string.notif_reply
        NotificationStore.COMMENT_LIKE -> R.string.notif_comment_like
        else -> R.string.notif_generic
    }

    // Icon + circle colour, matching the badges in the design
    private fun badgeFor(type: String): Pair<Int, Int> = when (type) {
        NotificationStore.FRIEND_REQUEST -> R.drawable.ic_person to R.color.kinnect_teal
        NotificationStore.FRIEND_ACCEPTED -> R.drawable.ic_friends to R.color.avatar_indigo
        NotificationStore.REACTION -> R.drawable.ic_heart to R.color.love_red
        NotificationStore.COMMENT, NotificationStore.REPLY -> R.drawable.ic_chat to R.color.avatar_green
        NotificationStore.COMMENT_LIKE -> R.drawable.ic_thumb_filled to R.color.kinnect_teal
        else -> R.drawable.ic_notifications to R.color.kinnect_teal
    }
}