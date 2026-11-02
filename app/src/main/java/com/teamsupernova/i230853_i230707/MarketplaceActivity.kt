package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.ImageView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.Query
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener

/*
  SCREEN 23 · Marketplace
  Live listings for sale, newest first, two per row. Sell puts up your own listing (photo, title, price, area);
  tap a listing to see it and message the seller; long-press your own to remove it. Opened from the Marketplace tab.
 */
class MarketplaceActivity : AppCompatActivity() {

    companion object {
        private const val LATEST = 100
    }

    private val db = FirebaseDatabase.getInstance().reference
    private lateinit var me: String
    private val listings = mutableListOf<Listing>()
    private lateinit var adapter: ListingAdapter
    private var query: Query? = null
    private var listener: ValueEventListener? = null

    // Sell dialog state
    private var sellPhoto: Uri? = null
    private var sellPreview: ImageView? = null
    private var sellAdd: View? = null

    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@registerForActivityResult
        sellPhoto = uri
        sellAdd?.visibility = View.GONE
        sellPreview?.let { preview ->
            preview.visibility = View.VISIBLE
            ImageUtils.thumbnail(this, uri, 720) { bitmap -> preview.setImageBitmap(bitmap) }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContentView(R.layout.activity_marketplace)

        // Pad the layout so content never sits under the status or navigation bar
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val user = FirebaseAuth.getInstance().currentUser
        if (user == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = user.uid

        // Top tab bar
        TabBar.setup(this, MarketplaceActivity::class.java)

        findViewById<View>(R.id.ll_market_sell).setOnClickListener { showSellDialog() }
        findViewById<View>(R.id.ll_market_categories).setOnClickListener {
            Toast.makeText(this, R.string.create_option_unavailable, Toast.LENGTH_SHORT).show()
        }

        adapter = ListingAdapter(listings, onOpen = { showListing(it) }, onLongPress = { confirmRemove(it) })
        val grid = findViewById<RecyclerView>(R.id.rv_market)
        grid.layoutManager = GridLayoutManager(this, 2)
        grid.adapter = adapter

        // The newest listings, live
        val latest = db.child("marketplace").orderByKey().limitToLast(LATEST)
        val onListings = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                listings.clear()
                listings.addAll(snapshot.children.mapNotNull { Listing.from(it) }.sortedByDescending { it.createdAt })
                adapter.notifyDataSetChanged()
                findViewById<View>(R.id.tv_market_empty).visibility = if (listings.isEmpty()) View.VISIBLE else View.GONE
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        latest.addValueEventListener(onListings)
        query = latest
        listener = onListings
    }

    // Sell: a photo and three fields; the listing is saved with its photo in one update
    private fun showSellDialog() {
        sellPhoto = null
        val form = layoutInflater.inflate(R.layout.dialog_sell, null)
        sellPreview = form.findViewById(R.id.iv_sell_photo)
        sellAdd = form.findViewById(R.id.iv_sell_add)
        form.findViewById<View>(R.id.rl_sell_photo).setOnClickListener {
            pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
        val etTitle = form.findViewById<EditText>(R.id.et_sell_title)
        val etPrice = form.findViewById<EditText>(R.id.et_sell_price)
        val etArea = form.findViewById<EditText>(R.id.et_sell_area)

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.sell_title)
            .setView(form)
            .setPositiveButton(R.string.sell_post, null)
            .setNegativeButton(R.string.cancel, null)
            .create()
        dialog.setOnShowListener {
            // Checked by hand so a missing field keeps the dialog open
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val title = etTitle.text.toString().trim()
                val price = etPrice.text.toString().toLongOrNull()
                val area = etArea.text.toString().trim()
                val photo = sellPhoto
                when {
                    photo == null -> Toast.makeText(this, R.string.sell_need_photo, Toast.LENGTH_SHORT).show()
                    title.isEmpty() -> etTitle.error = getString(R.string.sell_need_field)
                    price == null -> etPrice.error = getString(R.string.sell_need_field)
                    area.isEmpty() -> etArea.error = getString(R.string.sell_need_field)
                    else -> {
                        saveListing(photo, title, price, area)
                        dialog.dismiss()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun saveListing(photo: Uri, title: String, price: Long, area: String) {
        Toast.makeText(this, R.string.sell_posting, Toast.LENGTH_SHORT).show()
        Thread {
            val image = ImageUtils.encode(this, photo, 1080, square = false, quality = 70)
            runOnUiThread {
                val id = db.child("marketplace").push().key
                if (image == null || id == null) {
                    Toast.makeText(this, R.string.create_post_failed, Toast.LENGTH_SHORT).show()
                    return@runOnUiThread
                }
                db.updateChildren(mapOf(
                    "marketplace/$id" to mapOf(
                        "sellerUid" to me, "title" to title, "price" to price,
                        "area" to area, "createdAt" to ServerValue.TIMESTAMP
                    ),
                    "marketplaceImages/$id" to image
                ))
            }
        }.start()
    }

    // Tap: the listing's details; Message seller opens your chat with them
    private fun showListing(listing: Listing) {
        Session.usersRef().child(listing.sellerUid).addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val seller = Session.displayName(snapshot)
                val details = getString(R.string.listing_details, listing.priceText, listing.area, seller)
                val builder = AlertDialog.Builder(this@MarketplaceActivity)
                    .setTitle(listing.title)
                    .setMessage(details)
                    .setNegativeButton(R.string.cancel, null)
                if (listing.sellerUid != me) {
                    builder.setPositiveButton(R.string.listing_message_seller) { _, _ ->
                        val chat = Intent(this@MarketplaceActivity, ChatActivity::class.java)
                        chat.putExtra(ChatActivity.EXTRA_UID, listing.sellerUid)
                        startActivity(chat)
                    }
                }
                builder.show()
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    // Long press on your own listing: take it down
    private fun confirmRemove(listing: Listing) {
        if (listing.sellerUid != me) return
        AlertDialog.Builder(this)
            .setTitle(R.string.listing_remove_title)
            .setPositiveButton(R.string.delete) { _, _ ->
                db.updateChildren(mapOf<String, Any?>(
                    "marketplace/${listing.id}" to null,
                    "marketplaceImages/${listing.id}" to null
                ))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onDestroy() {
        super.onDestroy()
        listener?.let { query?.removeEventListener(it) }
    }
}
