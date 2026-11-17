package com.teamsupernova.i230853_i230707

import android.app.Activity
import android.view.View
import android.widget.ImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.load.engine.DiskCacheStrategy
import java.io.File

/*
  Shows pictures stored on our server (profile pictures, covers, post photos) with Glide.
  Glide keeps a copy on the phone, so pictures you've already seen still show when you're offline.
  A path can also be a file on the phone (a photo picked offline that hasn't been uploaded yet).
 */
object Media {

    fun load(imageView: ImageView, path: String?, placeholder: Int = 0) {
        if ((imageView.context as? Activity)?.isDestroyed == true) return
        val url = Api.mediaUrl(path)
        if (url == null) {
            Glide.with(imageView).clear(imageView)
            if (placeholder != 0) imageView.setImageResource(placeholder) else imageView.setImageDrawable(null)
            return
        }
        val source: Any = if (url.startsWith("/")) File(url) else url
        var request = Glide.with(imageView).load(source).diskCacheStrategy(DiskCacheStrategy.ALL)
        if (placeholder != 0) request = request.placeholder(placeholder).error(placeholder)
        request.into(imageView)
    }

    // Profile pictures sit on top of the initials circle: shown if there is a picture, otherwise hidden
    fun showAvatar(imageView: ImageView, path: String?) {
        if (path.isNullOrEmpty()) {
            if ((imageView.context as? Activity)?.isDestroyed != true) Glide.with(imageView).clear(imageView)
            imageView.setImageDrawable(null)
            imageView.visibility = View.GONE
        } else {
            imageView.visibility = View.VISIBLE
            load(imageView, path)
        }
    }
}
