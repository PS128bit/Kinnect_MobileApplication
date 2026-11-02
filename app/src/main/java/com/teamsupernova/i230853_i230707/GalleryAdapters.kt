package com.teamsupernova.i230853_i230707

import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

/*
  The phone's photos (item_picker_photo): teal frame on the previewed photo, numbered badge on selected ones,
  empty ring on the others while "Select multiple" is on.
 */
class PickerAdapter(
    private val photos: List<Uri>,
    private val selectedNumber: (Uri) -> Int,   // 1, 2, 3… or 0 if not selected
    private val isPreviewed: (Uri) -> Boolean,
    private val isMultiSelect: () -> Boolean,
    private val onTap: (Uri) -> Unit
) : RecyclerView.Adapter<PickerAdapter.ViewHolder>() {

    companion object {
        private const val THUMB_SIZE = 240
    }

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivPhoto: ImageView = view.findViewById(R.id.iv_pick_photo)
        val vFrame: View = view.findViewById(R.id.v_pick_frame)
        val tvBadge: TextView = view.findViewById(R.id.tv_pick_badge)
        val vRing: View = view.findViewById(R.id.v_pick_ring)
        var boundUri: Uri? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_picker_photo, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = photos.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val uri = photos[position]
        holder.boundUri = uri

        holder.ivPhoto.setImageDrawable(null)
        ImageUtils.thumbnail(holder.itemView.context, uri, THUMB_SIZE) { bitmap ->
            if (holder.boundUri == uri) holder.ivPhoto.setImageBitmap(bitmap)
        }

        val number = selectedNumber(uri)
        holder.vFrame.visibility = if (isPreviewed(uri)) View.VISIBLE else View.GONE
        holder.tvBadge.visibility = if (number > 0) View.VISIBLE else View.GONE
        holder.tvBadge.text = number.toString()
        holder.vRing.visibility = if (number == 0 && isMultiSelect()) View.VISIBLE else View.GONE

        holder.itemView.setOnClickListener { onTap(uri) }
    }
}

/*
  Photos added to a new post (item_create_photo), shown sideways in Create post; X removes one.
 */
class SelectedPhotoAdapter(
    private val photos: List<Uri>,
    private val onRemove: (Int) -> Unit
) : RecyclerView.Adapter<SelectedPhotoAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivPhoto: ImageView = view.findViewById(R.id.iv_create_photo)
        val ivRemove: ImageView = view.findViewById(R.id.iv_create_photo_remove)
        var boundUri: Uri? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_create_photo, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = photos.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val uri = photos[position]
        holder.boundUri = uri
        holder.ivPhoto.setImageDrawable(null)
        ImageUtils.thumbnail(holder.itemView.context, uri, 300) { bitmap ->
            if (holder.boundUri == uri) holder.ivPhoto.setImageBitmap(bitmap)
        }
        holder.ivRemove.setOnClickListener {
            val index = holder.bindingAdapterPosition
            if (index != RecyclerView.NO_POSITION) onRemove(index)
        }
    }
}

/*
  Full-screen pages for Post photos (item_photo_page), one per photo of the post.
 */
class PhotoPageAdapter(
    private val postId: String,
    private val count: Int
) : RecyclerView.Adapter<PhotoPageAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivPhoto: ImageView = view as ImageView
        var boundIndex = -1
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val view = LayoutInflater.from(parent.context).inflate(R.layout.item_photo_page, parent, false)
        return ViewHolder(view)
    }

    override fun getItemCount(): Int = count

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.boundIndex = position
        holder.ivPhoto.setImageDrawable(null)
        PostImages.load(postId, position, ImageUtils.POST_SIZE) { bitmap ->
            if (holder.boundIndex == position) holder.ivPhoto.setImageBitmap(bitmap)
        }
    }
}