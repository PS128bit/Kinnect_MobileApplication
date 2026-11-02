package com.teamsupernova.i230853_i230707

import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.RecyclerView

/*
  A person on the Friends tab, with when they sent the request (null for suggestions) and our mutual friends.
 */
data class FriendCard(val person: Person, val time: Long?, val mutualIds: List<String>)

/*
  Friend requests (Confirm / Delete) and People you may know (Add friend ⇄ Requested / Remove), item_friend_card.
 */
class FriendCardAdapter(
    private val cards: List<FriendCard>,
    private val isRequest: Boolean,
    private val stateOf: (String) -> Friends.State,
    private val onOpen: (Person) -> Unit,
    private val onPrimary: (Person) -> Unit,
    private val onSecondary: (Person) -> Unit
) : RecyclerView.Adapter<FriendCardAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvInitials: TextView = view.findViewById(R.id.tv_card_initials)
        val ivPhoto: ImageView = view.findViewById(R.id.iv_card_photo)
        val tvName: TextView = view.findViewById(R.id.tv_card_name)
        val tvTime: TextView = view.findViewById(R.id.tv_card_time)
        val llMutual: View = view.findViewById(R.id.ll_card_mutual)
        val vMutual1: View = view.findViewById(R.id.v_card_mutual_1)
        val vMutual2: View = view.findViewById(R.id.v_card_mutual_2)
        val tvMutual: TextView = view.findViewById(R.id.tv_card_mutual)
        val btnPrimary: Button = view.findViewById(R.id.btn_card_primary)
        val btnSecondary: Button = view.findViewById(R.id.btn_card_secondary)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_friend_card, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = cards.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val card = cards[position]
        val person = card.person
        val context = holder.itemView.context

        holder.tvName.text = person.name
        holder.tvInitials.text = Session.initialsOf(person.name)
        holder.tvInitials.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(person.uid)))
        ImageUtils.showPhoto(holder.ivPhoto, person.photo)

        // Requests show how long ago they were sent
        if (card.time != null) {
            holder.tvTime.text = TimeAgo.short(context, card.time)
            holder.tvTime.visibility = View.VISIBLE
        } else {
            holder.tvTime.visibility = View.GONE
        }

        // Mutual friends: a dot in each of the first two mutual friends' colours, then the count
        val mutual = card.mutualIds
        if (mutual.isEmpty()) {
            holder.llMutual.visibility = View.GONE
        } else {
            holder.llMutual.visibility = View.VISIBLE
            holder.vMutual1.backgroundTintList =
                ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(mutual[0])))
            if (mutual.size >= 2) {
                holder.vMutual2.visibility = View.VISIBLE
                holder.vMutual2.backgroundTintList =
                    ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(mutual[1])))
            } else {
                holder.vMutual2.visibility = View.GONE
            }
            holder.tvMutual.text = context.resources.getQuantityString(R.plurals.mutual_friends, mutual.size, mutual.size)
        }

        // Buttons
        if (isRequest) {
            styleButton(holder.btnPrimary, R.string.confirm, R.color.kinnect_teal, R.color.white)
            styleButton(holder.btnSecondary, R.string.delete, R.color.pill_grey, R.color.text_primary)
        } else {
            if (stateOf(person.uid) == Friends.State.SENT) {
                styleButton(holder.btnPrimary, R.string.other_requested, R.color.pill_grey, R.color.text_primary)
            } else {
                styleButton(holder.btnPrimary, R.string.other_add_friend, R.color.kinnect_teal, R.color.white)
            }
            styleButton(holder.btnSecondary, R.string.friend_remove, R.color.pill_grey, R.color.text_primary)
        }

        holder.itemView.setOnClickListener { onOpen(person) }
        holder.btnPrimary.setOnClickListener { onPrimary(person) }
        holder.btnSecondary.setOnClickListener { onSecondary(person) }
    }

    private fun styleButton(button: Button, label: Int, background: Int, textColor: Int) {
        val context = button.context
        button.setText(label)
        ViewCompat.setBackgroundTintList(button, ColorStateList.valueOf(ContextCompat.getColor(context, background)))
        button.setTextColor(ContextCompat.getColor(context, textColor))
    }
}