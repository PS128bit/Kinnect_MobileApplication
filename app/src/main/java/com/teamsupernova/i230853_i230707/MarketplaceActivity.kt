package com.teamsupernova.i230853_i230707

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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

/*
  SCREEN 23 · Marketplace
  Listings for sale, newest first, two per row. Sell puts up your own listing (photo, title, price, area);
  tap a listing to see it and message the seller; long-press your own to remove it. Opened from the Marketplace tab.
  Listings are read from SQLite (offline too) and refreshed from the server every 15 seconds while open;
  Sell works offline (the listing uploads when there is a connection).
 */
class MarketplaceActivity : AppCompatActivity() {

    companion object {
        private const val REFRESH_MS = 15_000L
    }

    private lateinit var me: String
    private val listings = mutableListOf<Listing>()
    private lateinit var adapter: ListingAdapter

    private val handler = Handler(Looper.getMainLooper())
    private val periodicRefresh = object : Runnable {
        override fun run() {
            MarketStore.refresh(tag = this@MarketplaceActivity)
            handler.postDelayed(this, REFRESH_MS)
        }
    }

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

        val myId = Account.userId
        if (myId == null) {
            Session.openFresh(this, LoginActivity::class.java)
            return
        }
        me = myId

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

        // Saved listings at once, then whenever they change (refresh, sold, uploaded)
        showListings()
        Changes.listen(this, Changes.LISTINGS) { showListings() }
    }

    private fun showListings() {
        listings.clear()
        listings.addAll(MarketStore.listings())
        adapter.notifyDataSetChanged()
        findViewById<View>(R.id.tv_market_empty).visibility = if (listings.isEmpty()) View.VISIBLE else View.GONE
    }

    // Sell: a photo and three fields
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
        MarketStore.sell(this, me, photo, title, price, area) { queued ->
            if (!queued) Toast.makeText(this, R.string.create_post_failed, Toast.LENGTH_SHORT).show()
        }
    }

    // Tap: the listing's details; Message seller opens your chat with them
    private fun showListing(listing: Listing) {
        val seller = LocalDb.user(listing.sellerUid)?.name ?: ""
        val details = getString(R.string.listing_details, listing.priceText, listing.area, seller)
        val builder = AlertDialog.Builder(this)
            .setTitle(listing.title)
            .setMessage(details)
            .setNegativeButton(R.string.cancel, null)
        if (listing.sellerUid != me) {
            builder.setPositiveButton(R.string.listing_message_seller) { _, _ ->
                val chat = Intent(this, ChatActivity::class.java)
                chat.putExtra(ChatActivity.EXTRA_UID, listing.sellerUid)
                startActivity(chat)
            }
        }
        builder.show()
    }

    // Long press on your own listing: take it down
    private fun confirmRemove(listing: Listing) {
        if (listing.sellerUid != me) return
        AlertDialog.Builder(this)
            .setTitle(R.string.listing_remove_title)
            .setPositiveButton(R.string.delete) { _, _ -> MarketStore.remove(listing) }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        if (!::me.isInitialized) return
        handler.removeCallbacks(periodicRefresh)
        handler.post(periodicRefresh)
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(periodicRefresh)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(periodicRefresh)
        Api.cancel(this)
    }
}
