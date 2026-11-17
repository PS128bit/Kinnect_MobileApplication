package com.teamsupernova.i230853_i230707

import android.content.Context
import android.content.res.ColorStateList
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.core.widget.ImageViewCompat
import androidx.recyclerview.widget.RecyclerView

/*
  Search result rows (item_search_person): avatar, name, "@username · mutual friends" and the friend button.
  A friend change made offline shows "Waiting to sync" until the server confirms it.
 */
class PeopleAdapter(
    private val people: List<Person>,
    private val stateOf: (String) -> Friends.State,
    private val onClick: (Person) -> Unit,
    private val onAction: (Person) -> Unit,
    private val isPending: (String) -> Boolean = { false }
) : RecyclerView.Adapter<PeopleAdapter.ViewHolder>() {

    // Holds the row's views so findViewById runs once per row, not on every scroll
    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvInitials: TextView = view.findViewById(R.id.tv_person_initials)
        val ivPhoto: ImageView = view.findViewById(R.id.iv_person_photo)
        val tvName: TextView = view.findViewById(R.id.tv_person_name)
        val tvSubtitle: TextView = view.findViewById(R.id.tv_person_subtitle)
        val ivAction: ImageView = view.findViewById(R.id.iv_person_action)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_search_person, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = people.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val person = people[position]
        val context = holder.itemView.context

        holder.tvName.text = person.name
        holder.tvInitials.text = Session.initialsOf(person.name)
        holder.tvInitials.backgroundTintList =
            ColorStateList.valueOf(ContextCompat.getColor(context, Session.avatarColor(person.uid)))
        Media.showAvatar(holder.ivPhoto, person.photo)

        val state = stateOf(person.uid)
        holder.tvSubtitle.text = subtitle(context, person, state, isPending(person.uid))
        styleButton(context, holder.ivAction, state)

        holder.itemView.setOnClickListener { onClick(person) }
        holder.ivAction.setOnClickListener { onAction(person) }
    }

    // "Friends · @omar.farooq · 3 mutual friends"
    private fun subtitle(context: Context, person: Person, state: Friends.State, pending: Boolean): String {
        val parts = mutableListOf<String>()
        if (pending) parts.add(context.getString(R.string.pending_sync))
        if (state == Friends.State.FRIENDS) parts.add(context.getString(R.string.search_sub_friends))
        if (person.username.isNotEmpty()) parts.add("@${person.username}")
        if (person.mutual > 0) {
            parts.add(context.resources.getQuantityString(R.plurals.mutual_friends, person.mutual, person.mutual))
        }
        return parts.joinToString(" · ")
    }

    // Round button: Add friend (light teal) · Requested (grey clock) · Confirm (teal) · Friends (grey)
    private fun styleButton(context: Context, button: ImageView, state: Friends.State) {
        val (background, icon, tint, description) = when (state) {
            Friends.State.NONE -> listOf(R.color.teal_light, R.drawable.ic_person_add, R.color.kinnect_teal, R.string.cd_add_friend)
            Friends.State.SENT -> listOf(R.color.pill_grey, R.drawable.ic_clock, R.color.text_secondary, R.string.cd_cancel_request)
            Friends.State.RECEIVED -> listOf(R.color.kinnect_teal, R.drawable.ic_person_add, R.color.white, R.string.cd_respond_request)
            Friends.State.FRIENDS -> listOf(R.color.pill_grey, R.drawable.ic_friends, R.color.text_primary, R.string.cd_friends)
        }
        button.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(context, background))
        button.setImageResource(icon)
        ImageViewCompat.setImageTintList(button, ColorStateList.valueOf(ContextCompat.getColor(context, tint)))
        button.contentDescription = context.getString(description)
    }
}