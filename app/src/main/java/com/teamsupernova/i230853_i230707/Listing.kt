package com.teamsupernova.i230853_i230707

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import org.json.JSONObject
import java.io.File
import java.text.NumberFormat
import java.util.Locale
import java.util.UUID

/*
  One thing for sale, as saved on the phone (SQLite table "listings").
  image: a path on our server, or the photo on the phone while the listing waits to upload (pending).
  failed: the server refused it.
 */
data class Listing(
    val id: String,
    val sellerUid: String,
    val title: String,
    val price: Long,
    val area: String,
    val image: String?,
    val createdAt: Long,
    val pending: Boolean = false,
    val failed: Boolean = false
) {
    // "Rs 45,000"
    val priceText: String get() = "Rs " + NumberFormat.getNumberInstance(Locale.US).format(price)

    // Listed in the last 24 hours
    val isNew: Boolean get() = System.currentTimeMillis() - createdAt < 24 * 60 * 60 * 1000L
}

/*
  Marketplace through our web services (marketplace/list.php, create.php, delete.php).
  A new listing is saved on the phone first and uploaded by the sync queue, so Sell works offline too.
 */
object MarketStore {

    private const val PHOTO_SIZE = 1080
    private val mainThread = Handler(Looper.getMainLooper())

    fun listings(): List<Listing> = LocalDb.listings()

    // The newest listings (with the sellers) from the server, saved for offline
    fun refresh(tag: Any? = null, onDone: (Boolean) -> Unit = {}) {
        Api.get("marketplace/list.php", tag = tag) { result ->
            val json = result.json
            if (!result.ok || json == null) return@get onDone(false)
            LocalDb.saveUsers(json.optJSONArray("people").objects())
            LocalDb.replaceListings(json.optJSONArray("listings").objects())
            Changes.notify(Changes.LISTINGS)
            onDone(true)
        }
    }

    // Shrinks the photo into the outbox folder, shows the listing at once and queues the upload
    fun sell(context: Context, me: String, photo: Uri, title: String, price: Long, area: String, onQueued: (Boolean) -> Unit) {
        val app = context.applicationContext
        val id = UUID.randomUUID().toString()
        Thread {
            val file = ImageUtils.compressToFile(app, photo, PHOTO_SIZE, square = false, File(Outbox.folder(app), "listing_$id.jpg"))
            mainThread.post {
                if (file == null) return@post onQueued(false)
                val now = System.currentTimeMillis()
                LocalDb.saveListing(
                    JSONObject().put("id", id).put("seller_id", me).put("title", title).put("price", price)
                        .put("area", area).put("image", file.absolutePath).put("created_at", now),
                    pending = true
                )
                Changes.notify(Changes.LISTINGS)
                val params = JSONObject().put("id", id).put("title", title).put("price", price)
                    .put("area", area).put("created_at", now)
                Outbox.add(Outbox.LISTING_CREATE, "marketplace/create.php", params, listOf("image" to file.absolutePath), id)
                onQueued(true)
            }
        }.start()
    }

    // Gone from the grid at once; the server takes it down (after the upload, if it's still queued)
    fun remove(listing: Listing) {
        LocalDb.deleteListing(listing.id)
        Changes.notify(Changes.LISTINGS)
        if (listing.failed) return
        Outbox.add(Outbox.LISTING_DELETE, "marketplace/delete.php", JSONObject().put("id", listing.id), entityId = listing.id)
    }

    // Runs on the sync thread when the server answered (reply = null: it refused)
    fun onSynced(action: LocalDb.Action, reply: JSONObject?) {
        if (action.type != Outbox.LISTING_CREATE) return
        val id = action.entityId ?: return
        if (LocalDb.listings().none { it.id == id }) return
        val listing = reply?.optJSONObject("listing")
        if (listing == null) LocalDb.markListingFailed(id) else LocalDb.saveListing(listing)
        Changes.notify(Changes.LISTINGS)
    }
}

/*
  Marketplace grid (item_listing): photo, "JUST LISTED" on the first day, price, title and area.
  A listing still uploading is a little faded.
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
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder =
        ViewHolder(LayoutInflater.from(parent.context).inflate(R.layout.item_listing, parent, false))

    override fun getItemCount(): Int = listings.size

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val listing = listings[position]
        val context = holder.itemView.context
        holder.tvPrice.text = listing.priceText
        holder.tvTitle.text = listing.title
        holder.tvArea.text = when {
            listing.failed -> context.getString(R.string.listing_not_posted)
            listing.pending -> context.getString(R.string.listing_posting)
            else -> listing.area
        }
        holder.tvNew.visibility = if (listing.isNew && !listing.pending && !listing.failed) View.VISIBLE else View.GONE
        holder.itemView.alpha = if (listing.pending || listing.failed) 0.7f else 1f
        holder.ivPhoto.contentDescription = listing.title
        Media.load(holder.ivPhoto, listing.image)
        holder.itemView.setOnClickListener { onOpen(listing) }
        holder.itemView.setOnLongClickListener {
            onLongPress(listing)
            true
        }
    }
}
