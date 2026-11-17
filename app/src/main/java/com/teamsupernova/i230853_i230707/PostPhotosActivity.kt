package com.teamsupernova.i230853_i230707

import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.TextView
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
import androidx.recyclerview.widget.RecyclerView

/*
  EXTRA SCREEN · Post photos
  All photos of a post, full screen; swipe left / right. Opened by tapping a photo in the feed.
 */
class PostPhotosActivity : AppCompatActivity() {

    companion object {
        // The post's photos (server paths, or files on the phone for a post still waiting to upload)
        const val EXTRA_IMAGES = "extra_images"
        const val EXTRA_START = "extra_start"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        setContentView(R.layout.activity_post_photos)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { v, insets ->
            val systemBars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(systemBars.left, systemBars.top, systemBars.right, systemBars.bottom)
            insets
        }

        val images = intent.getStringArrayListExtra(EXTRA_IMAGES) ?: arrayListOf()
        val count = images.size
        if (count == 0) {
            finish()
            return
        }
        val start = intent.getIntExtra(EXTRA_START, 0).coerceIn(0, count - 1)

        findViewById<View>(R.id.iv_photos_close).setOnClickListener { finish() }
        val tvCounter = findViewById<TextView>(R.id.tv_photos_counter)

        // Sideways list + PagerSnapHelper: each swipe stops exactly on the next photo
        val pages = findViewById<RecyclerView>(R.id.rv_photos)
        val layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        pages.layoutManager = layoutManager
        pages.adapter = PhotoPageAdapter(images)
        val snapHelper = PagerSnapHelper()
        snapHelper.attachToRecyclerView(pages)
        layoutManager.scrollToPosition(start)

        // "2 / 7" follows the swipes
        tvCounter.text = getString(R.string.photos_counter, start + 1, count)
        pages.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (newState != RecyclerView.SCROLL_STATE_IDLE) return
                val page = snapHelper.findSnapView(layoutManager)?.let { layoutManager.getPosition(it) } ?: return
                tvCounter.text = getString(R.string.photos_counter, page + 1, count)
            }
        })
    }
}