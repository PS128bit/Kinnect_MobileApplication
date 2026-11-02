package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView

/*
  Home feed rows (item_post): author, time, text, the photo grid with "+N", reaction / comment counts,
  and Like (tap = Reaction picker, long press = quick Like) / Comment / Share.
 */
class PostAdapter(
    private val posts: List<Post>,
    private val me: String,
    private val personOf: (String) -> Person?,
    private val onOpenAuthor: (String) -> Unit,
    private val onOpenPhotos: (Post, Int) -> Unit,
    private val onLike: (Post) -> Unit,
    private val onQuickLike: (Post) -> Unit,
    private val onComment: (Post) -> Unit,
    private val onShare: (Post) -> Unit,
    private val onMore: (Post) -> Unit,
    private val onHide: (Post) -> Unit
) : RecyclerView.Adapter<PostAdapter.ViewHolder>() {

    companion object {
        // Feed photos don't need to be bigger than the screen width
        private const val FEED_PHOTO_SIZE = 720
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvAvatar: TextView = view.findViewById(R.id.tv_post_avatar)
        val ivAvatar: ImageView = view.findViewById(R.id.iv_post_avatar)
        val tvAuthor: TextView = view.findViewById(R.id.tv_post_author)
        val tvTime: TextView = view.findViewById(R.id.tv_post_time)
        val tvText: TextView = view.findViewById(R.id.tv_post_text)
        val llPhotos: View = view.findViewById(R.id.ll_post_photos)
        val llRight: View = view.findViewById(R.id.ll_post_photos_right)
        val rlThird: View = view.findViewById(R.id.rl_post_more_photos)
        val photos: List<ImageView> = listOf(
            view.findViewById(R.id.iv_post_photo_1),
            view.findViewById(R.id.iv_post_photo_2),
            view.findViewById(R.id.iv_post_photo_3)
        )
        val vDim: View = view.findViewById(R.id.v_post_photos_dim)
        val tvMore: TextView = view.findViewById(R.id.tv_post_more_photos)
        val llReactions: View = view.findViewById(R.id.ll_post_reactions)
        val reactionIcons: List<ImageView> = listOf(
            view.findViewById(R.id.iv_post_react_1),
            view.findViewById(R.id.iv_post_react_2),
            view.findViewById(R.id.iv_post_react_3)
        )
        val tvReactionCount: TextView = view.findViewById(R.id.tv_post_reaction_count)
        val tvCounts: TextView = view.findViewById(R.id.tv_post_counts)
        val llLike: View = view.findViewById(R.id.ll_action_like)
        val ivLike: ImageView = view.findViewById(R.id.iv_action_like)
        val tvLike: TextView = view.findViewById(R.id.tv_action_like)

        // Which post this row shows right now; photos arriving late check it before showing
        var boundPostId: String? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_post, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = posts.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val post = posts[position]
        val context = holder.itemView.context
        holder.boundPostId = post.id

        // Author
        val author = personOf(post.authorUid)
        val name = author?.name ?: ""
        holder.tvAuthor.text = name
        holder.tvAvatar.text = Session.initialsOf(name)
        holder.tvAvatar.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(post.authorUid)))
        ImageUtils.showPhoto(holder.ivAvatar, author?.photo)
        holder.tvTime.text = context.getString(R.string.post_time_format, TimeAgo.short(context, post.timestamp))

        // Text, in the colour picked when posting
        holder.tvText.text = post.text
        holder.tvText.visibility = if (post.text.isEmpty()) View.GONE else View.VISIBLE
        holder.tvText.setTextColor(post.textColor ?: ContextCompat.getColor(context, R.color.text_primary))

        bindPhotos(holder, post)

        // Reaction badges + "You and 3 others" on the left, "2 comments" on the right
        val hasCounts = post.reactions.isNotEmpty() || post.commentCount > 0
        holder.llReactions.visibility = if (hasCounts) View.VISIBLE else View.GONE
        Reactions.bindSummary(holder.reactionIcons, holder.tvReactionCount, post.reactions, me)
        holder.tvCounts.text = if (post.commentCount > 0) {
            context.resources.getQuantityString(R.plurals.comments_count, post.commentCount, post.commentCount)
        } else ""

        // Like button shows your own reaction
        Reactions.bindLikeButton(holder.ivLike, holder.tvLike, post.reactions[me])

        val openAuthor = View.OnClickListener { onOpenAuthor(post.authorUid) }
        holder.tvAvatar.setOnClickListener(openAuthor)
        holder.ivAvatar.setOnClickListener(openAuthor)
        holder.tvAuthor.setOnClickListener(openAuthor)
        holder.llLike.setOnClickListener { onLike(post) }
        holder.llLike.setOnLongClickListener {
            onQuickLike(post)
            true
        }
        holder.itemView.findViewById<View>(R.id.ll_action_comment).setOnClickListener { onComment(post) }
        holder.itemView.findViewById<View>(R.id.ll_action_share).setOnClickListener { onShare(post) }
        holder.itemView.findViewById<View>(R.id.iv_post_more).setOnClickListener { onMore(post) }
        holder.itemView.findViewById<View>(R.id.iv_post_close).setOnClickListener { onHide(post) }
    }

    // 1 photo: full width · 2: side by side · 3+: tall left + two stacked right, "+N" on the last if more
    private fun bindPhotos(holder: ViewHolder, post: Post) {
        val count = post.imageCount
        if (count == 0) {
            holder.llPhotos.visibility = View.GONE
            return
        }
        holder.llPhotos.visibility = View.VISIBLE
        val density = holder.itemView.resources.displayMetrics.density
        holder.llPhotos.layoutParams.height = ((if (count == 1) 320 else 264) * density).toInt()
        holder.llPhotos.requestLayout()
        holder.llRight.visibility = if (count >= 2) View.VISIBLE else View.GONE
        holder.rlThird.visibility = if (count >= 3) View.VISIBLE else View.GONE

        val extra = count - 3
        holder.vDim.visibility = if (extra > 0) View.VISIBLE else View.GONE
        holder.tvMore.visibility = if (extra > 0) View.VISIBLE else View.GONE
        holder.tvMore.text = holder.itemView.context.getString(R.string.more_photos_format, extra)

        for ((index, imageView) in holder.photos.withIndex()) {
            imageView.setImageDrawable(null)
            imageView.setOnClickListener { onOpenPhotos(post, index) }
            if (index >= count) continue
            PostImages.load(post.id, index, FEED_PHOTO_SIZE) { bitmap ->
                // The row may now show a different post (rows are reused while scrolling)
                if (holder.boundPostId == post.id) imageView.setImageBitmap(bitmap)
            }
        }
        holder.vDim.setOnClickListener { onOpenPhotos(post, 2) }
    }
}

/*
  Shows one ready-made view as a list row (the composer + stories at the top of the feed).
 */
class SingleViewAdapter(private val view: View) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        (view.parent as? ViewGroup)?.removeView(view)
        return object : RecyclerView.ViewHolder(view) {}
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {}

    override fun getItemCount(): Int = 1
}