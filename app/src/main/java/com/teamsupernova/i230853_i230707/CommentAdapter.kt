package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.util.TypedValue
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.RelativeLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

/*
  Rows of Comments: each top comment, its replies (smaller and pushed in, with a thread line)
  and "View N more replies" when a comment has more than two.
 */
class CommentAdapter(
    private val rows: List<Row>,
    private val postId: String,
    private val me: String,
    private val personOf: (String) -> Person?,
    private val onOpenAuthor: (String) -> Unit,
    private val onLike: (Comment) -> Unit,
    private val onReply: (Comment) -> Unit,
    private val onLongPress: (Comment) -> Unit,
    private val onShowMore: (String) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    sealed class Row {
        // mention = "@Name" shown in front of a reply that answers someone other than the top comment's author
        data class Item(val comment: Comment, val isReply: Boolean, val mention: String?) : Row()
        data class More(val parentId: String, val count: Int) : Row()
    }

    companion object {
        private const val TYPE_COMMENT = 0
        private const val TYPE_MORE = 1
        private const val PHOTO_SIZE = 540
    }

    class CommentHolder(view: View) : RecyclerView.ViewHolder(view) {
        val rlAvatar: View = view.findViewById(R.id.rl_comment_avatar)
        val tvAvatar: TextView = view.findViewById(R.id.tv_comment_avatar)
        val ivAvatar: ImageView = view.findViewById(R.id.iv_comment_avatar)
        val ivThread: View = view.findViewById(R.id.iv_comment_thread)
        val llBubble: View = view.findViewById(R.id.ll_comment_bubble)
        val tvName: TextView = view.findViewById(R.id.tv_comment_name)
        val tvText: TextView = view.findViewById(R.id.tv_comment_text)
        val ivPhoto: ImageView = view.findViewById(R.id.iv_comment_photo)
        val tvTime: TextView = view.findViewById(R.id.tv_comment_time)
        val tvLike: TextView = view.findViewById(R.id.tv_comment_like)
        val tvReply: TextView = view.findViewById(R.id.tv_comment_reply)
        val llLikes: View = view.findViewById(R.id.ll_comment_likes)
        val tvLikeCount: TextView = view.findViewById(R.id.tv_comment_like_count)

        // Which comment this row shows right now; a photo arriving late checks it before showing
        var boundId: String? = null
    }

    class MoreHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvMore: TextView = view.findViewById(R.id.tv_comment_more)
    }

    override fun getItemViewType(position: Int): Int =
        if (rows[position] is Row.More) TYPE_MORE else TYPE_COMMENT

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_MORE) {
            MoreHolder(inflater.inflate(R.layout.item_comment_more, parent, false))
        } else {
            CommentHolder(inflater.inflate(R.layout.item_comment, parent, false))
        }
    }

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = rows[position]) {
            is Row.More -> {
                holder as MoreHolder
                holder.tvMore.text = holder.itemView.resources
                    .getQuantityString(R.plurals.view_more_replies, row.count, row.count)
                holder.tvMore.setOnClickListener { onShowMore(row.parentId) }
            }
            is Row.Item -> bindComment(holder as CommentHolder, row, position)
        }
    }

    private fun bindComment(holder: CommentHolder, row: Row.Item, position: Int) {
        val comment = row.comment
        val context = holder.itemView.context
        val density = context.resources.displayMetrics.density
        holder.boundId = comment.id

        // A reply: smaller avatar, pushed in, with the thread line. A top comment: full size at the edge.
        val params = holder.rlAvatar.layoutParams as RelativeLayout.LayoutParams
        val size = if (row.isReply) 30 else 36
        params.width = (size * density).toInt()
        params.height = (size * density).toInt()
        params.marginStart = ((if (row.isReply) 58 else 16) * density).toInt()
        params.topMargin = ((if (row.isReply) 16 else if (position == 0) 12 else 18) * density).toInt()
        holder.rlAvatar.layoutParams = params
        holder.tvAvatar.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (row.isReply) 11f else 13f)
        holder.ivThread.visibility = if (row.isReply) View.VISIBLE else View.GONE

        // Who wrote it
        val author = personOf(comment.uid)
        val name = author?.name ?: ""
        holder.tvName.text = name
        holder.tvAvatar.text = Session.initialsOf(name)
        holder.tvAvatar.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(comment.uid)))
        ImageUtils.showPhoto(holder.ivAvatar, author?.photo)

        // The text, with "@Name" in teal in front when answering someone in the thread
        val text = SpannableStringBuilder()
        if (row.mention != null) {
            text.append("@").append(row.mention)
            text.setSpan(ForegroundColorSpan(ContextCompat.getColor(context, R.color.kinnect_teal)),
                0, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append(" ")
        }
        text.append(comment.text)
        holder.tvText.text = text
        holder.tvText.visibility = if (text.isBlank()) View.GONE else View.VISIBLE

        // Photo (image comments)
        holder.ivPhoto.setImageDrawable(null)
        holder.ivPhoto.visibility = if (comment.hasImage) View.VISIBLE else View.GONE
        if (comment.hasImage) {
            CommentStore.loadImage(postId, comment.id, PHOTO_SIZE) { bitmap ->
                if (holder.boundId == comment.id) holder.ivPhoto.setImageBitmap(bitmap)
            }
        }

        // Time, Like (teal once you've liked it), Reply, and the like count pill
        holder.tvTime.text = TimeAgo.short(context, comment.timestamp)
        val liked = me in comment.likes
        holder.tvLike.setTextColor(ContextCompat.getColor(context, if (liked) R.color.kinnect_teal else R.color.text_secondary))
        holder.llLikes.visibility = if (comment.likes.isEmpty()) View.GONE else View.VISIBLE
        holder.tvLikeCount.text = comment.likes.size.toString()

        val openAuthor = View.OnClickListener { onOpenAuthor(comment.uid) }
        holder.rlAvatar.setOnClickListener(openAuthor)
        holder.tvName.setOnClickListener(openAuthor)
        holder.tvLike.setOnClickListener { onLike(comment) }
        holder.tvReply.setOnClickListener { onReply(comment) }
        holder.llBubble.setOnLongClickListener {
            onLongPress(comment)
            true
        }
    }
}