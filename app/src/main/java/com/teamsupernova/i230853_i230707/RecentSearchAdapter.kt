package com.teamsupernova.i230853_i230707

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/*
  Rows (item_recent_search): tap to search again, X to remove.
 */
class RecentSearchAdapter(
    private val recents: List<String>,
    private val onClick: (String) -> Unit,
    private val onRemove: (String) -> Unit
) : RecyclerView.Adapter<RecentSearchAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val tvText: TextView = view.findViewById(R.id.tv_recent_text)
        val ivRemove: ImageView = view.findViewById(R.id.iv_recent_remove)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_recent_search, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = recents.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val text = recents[position]
        holder.tvText.text = text
        holder.itemView.setOnClickListener { onClick(text) }
        holder.ivRemove.setOnClickListener { onRemove(text) }
    }
}