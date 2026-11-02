package com.teamsupernova.i230853_i230707

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import java.text.NumberFormat
import java.util.Locale

/*
  One thing for sale: marketplace/{id}: sellerUid, title, price, area, createdAt. Its photo is in marketplaceImages/{id}.
 */
data class Listing(
    val id: String,
    val sellerUid: String,
    val title: String,
    val price: Long,
    val area: String,
    val createdAt: Long
) {
    // "Rs 45,000"
    val priceText: String get() = "Rs " + NumberFormat.getNumberInstance(Locale.US).format(price)

    // Listed in the last 24 hours
    val isNew: Boolean get() = System.currentTimeMillis() - createdAt < 24 * 60 * 60 * 1000L

    companion object {
        fun from(snapshot: DataSnapshot): Listing? {
            val id = snapshot.key ?: return null
            return Listing(
                id = id,
                sellerUid = snapshot.child("sellerUid").getValue(String::class.java) ?: return null,
                title = snapshot.child("title").getValue(String::class.java) ?: "",
                price = snapshot.child("price").getValue(Long::class.java) ?: 0L,
                area = snapshot.child("area").getValue(String::class.java) ?: "",
                createdAt = snapshot.child("createdAt").getValue(Long::class.java) ?: System.currentTimeMillis()
            )
        }

        fun loadPhoto(id: String, onLoaded: (android.graphics.Bitmap?) -> Unit) {
            val key = "listing:$id"
            ImageUtils.cached(key)?.let {
                onLoaded(it)
                return
            }
            FirebaseDatabase.getInstance().getReference("marketplaceImages").child(id)
                .addListenerForSingleValueEvent(object : ValueEventListener {
                    override fun onDataChange(snapshot: DataSnapshot) {
                        ImageUtils.decodeAsync(key, snapshot.getValue(String::class.java), 540, onLoaded)
                    }

                    override fun onCancelled(error: DatabaseError) = onLoaded(null)
                })
        }
    }
}

/*
  Marketplace grid (item_listing): photo, "JUST LISTED" on the first day, price, title and area.
 */
class ListingAdapter(
    private val listings: List<Listing>,
    private val onOpen: (Listing) -> Unit,
    private val onLongPress: (Listing) -> Unit
) : RecyclerView.Adapter<ListingAdapter.ViewHolder>() {

    class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        val ivPhoto: ImageView = view.findViewById(R.id.iv_listing_photo)
        val tvNew: View = view.findViewById(R.id.tv_listing_new)
        val tvPrice: TextView = view.findViewById(R.id.tv_listing_price)
        val tvTitle: TextView = view.findViewById(R.id.tv_listing_title)
        val tvArea: TextView = view.findViewById(R.id.tv_listing_area)
        var boundId: String? = null
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_listing, parent, false))

    override fun getItemCount(): Int = listings.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val listing = listings[position]
        holder.boundId = listing.id
        holder.tvPrice.text = listing.priceText
        holder.tvTitle.text = listing.title
        holder.tvArea.text = listing.area
        holder.tvNew.visibility = if (listing.isNew) View.VISIBLE else View.GONE
        holder.ivPhoto.contentDescription = listing.title
        holder.ivPhoto.setImageDrawable(null)
        Listing.loadPhoto(listing.id) { bitmap ->
            if (holder.boundId == listing.id) holder.ivPhoto.setImageBitmap(bitmap)
        }
        holder.itemView.setOnClickListener { onOpen(listing) }
        holder.itemView.setOnLongClickListener {
            onLongPress(listing)
            true
        }
    }
}
