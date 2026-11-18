package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import org.json.JSONObject

/*
  Six reactions per post, one per person (posts/react.php). Choosing the same one again removes it; choosing
  another one replaces it. The change shows at once and goes through the offline queue.
 */
object Reactions {

    const val LIKE = "like"
    const val LOVE = "love"
    const val HAHA = "haha"
    const val WOW = "wow"
    const val SAD = "sad"
    const val ANGRY = "angry"

    // Same order as the faces in the picker
    val TYPES = listOf(LIKE, LOVE, HAHA, WOW, SAD, ANGRY)

    fun icon(type: String): Int = when (type) {
        LOVE -> R.drawable.react_love
        HAHA -> R.drawable.react_haha
        WOW -> R.drawable.react_wow
        SAD -> R.drawable.react_sad
        ANGRY -> R.drawable.react_angry
        else -> R.drawable.react_like
    }

    fun label(type: String): Int = when (type) {
        LOVE -> R.string.reaction_love
        HAHA -> R.string.reaction_haha
        WOW -> R.string.reaction_wow
        SAD -> R.string.reaction_sad
        ANGRY -> R.string.reaction_angry
        else -> R.string.reaction_like
    }

    // Colour of the Like button once you have reacted
    fun color(type: String): Int = when (type) {
        LIKE -> R.color.kinnect_teal
        LOVE -> R.color.love_red
        ANGRY -> R.color.accent_orange
        else -> R.color.reaction_yellow
    }

    // Saves your reaction. Same as before = take it back. (The server tells the author the first time you react.)
    fun choose(post: Post, me: String, type: String) {
        val newType = if (post.reactions[me] == type) null else type
        LocalDb.setMyReaction(post.id, me, newType)
        Changes.notify(Changes.POSTS)
        val params = JSONObject().put("post_id", post.id).put("type", newType ?: "")
        Outbox.add(Outbox.REACTION, "posts/react.php", params, entityId = post.id)
    }

    // The server answered (reply = null: it refused, e.g. the post was deleted)
    fun onSynced(action: LocalDb.Action, reply: JSONObject?) {
        val postId = action.entityId ?: return
        // More changes to this post are still waiting: keep showing the phone's version
        if (LocalDb.hasPendingActionsFor(postId)) return
        val post = reply?.optJSONObject("post")
        if (post == null) {
            LocalDb.deletePost(postId)
            PostStore.refresh()
        } else if (LocalDb.post(postId) != null) {
            LocalDb.savePost(post)
        }
        Changes.notify(Changes.POSTS)
    }

    // Long press on Like in the feed: Like if you haven't reacted, otherwise remove your reaction
    fun toggleLike(post: Post, me: String) {
        choose(post, me, post.reactions[me] ?: LIKE)
    }

    // The (up to) three most used reactions on a post, most used first
    fun topTypes(reactions: Map<String, String>): List<String> =
        reactions.values.groupingBy { it }.eachCount()
            .entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { TYPES.indexOf(it.key) })
            .take(3).map { it.key }

    // "You", "You and 4 others" or just "5"
    fun countText(view: View, reactions: Map<String, String>, me: String): String {
        val resources = view.resources
        val total = reactions.size
        return when {
            me !in reactions -> total.toString()
            total == 1 -> resources.getString(R.string.reactions_you)
            else -> resources.getQuantityString(R.plurals.reactions_you_and_others, total - 1, total - 1)
        }
    }

    // Fills the little reaction badges + count under a post
    fun bindSummary(icons: List<ImageView>, tvCount: TextView, reactions: Map<String, String>, me: String) {
        val top = topTypes(reactions)
        for ((index, badge) in icons.withIndex()) {
            if (index < top.size) {
                badge.setImageResource(icon(top[index]))
                badge.visibility = View.VISIBLE
            } else {
                badge.visibility = View.GONE
            }
        }
        tvCount.text = if (reactions.isEmpty()) "" else countText(tvCount, reactions, me)
    }

    // Like button: your reaction's face, name and colour, or the plain grey thumb if you haven't reacted
    fun bindLikeButton(iv: ImageView, tv: TextView, myType: String?) {
        val context = iv.context
        if (myType != null) {
            iv.setImageResource(icon(myType))
            // The reaction drawables carry their own colours, so drop the grey tint
            ImageViewCompat.setImageTintList(iv, null)
            tv.setText(label(myType))
            tv.setTextColor(ContextCompat.getColor(context, color(myType)))
        } else {
            iv.setImageResource(R.drawable.ic_like)
            ImageViewCompat.setImageTintList(iv,
                ColorStateList.valueOf(ContextCompat.getColor(context, R.color.text_secondary)))
            tv.setText(R.string.action_like)
            tv.setTextColor(ContextCompat.getColor(context, R.color.text_secondary))
        }
    }
}