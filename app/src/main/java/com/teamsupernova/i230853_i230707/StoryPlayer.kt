package com.teamsupernova.i230853_i230707

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.view.View
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.VideoView
import androidx.core.content.ContextCompat

/*
  Plays a list of stories one after another: the photo for 5 seconds or the whole video,
  with one progress bar per story at the top. Used by the Story viewer and Your story.
 */
class StoryPlayer(
    private val photo: ImageView,
    private val video: VideoView,
    private val bars: LinearLayout,
    private val onShow: (Story, Int) -> Unit,   // a story starts: update the header, label, etc.
    private val onEnd: () -> Unit               // after the last story
) {

    companion object {
        private const val PHOTO_TIME = 5000L
    }

    var stories = listOf<Story>()
        private set
    var index = 0
        private set

    private var animator: ValueAnimator? = null
    // Changes every time another story is shown, so a late download for an old one is ignored
    private var token = 0
    private var paused = false

    val current: Story? get() = stories.getOrNull(index)

    fun play(list: List<Story>, start: Int) {
        stories = list
        buildBars()
        show(start.coerceIn(0, list.size - 1))
    }

    fun next() {
        if (index + 1 < stories.size) show(index + 1) else onEnd()
    }

    fun previous() = show((index - 1).coerceAtLeast(0))

    fun pause() {
        paused = true
        animator?.pause()
        if (video.isPlaying) video.pause()
    }

    fun resume() {
        paused = false
        animator?.resume()
        if (current?.isVideo == true && video.visibility == View.VISIBLE) video.start()
    }

    fun release() {
        stopTimer()
        video.stopPlayback()
    }

    private fun show(position: Int) {
        val story = stories.getOrNull(position) ?: return
        stopTimer()
        index = position
        val myToken = ++token
        setProgress(position, 0f)
        onShow(story, position)

        if (story.isVideo) {
            photo.visibility = View.GONE
            video.visibility = View.VISIBLE
            video.stopPlayback()
            StoryStore.loadVideo(video.context, story) { file ->
                if (myToken != token) return@loadVideo
                if (file == null) {
                    startTimer(PHOTO_TIME)
                    return@loadVideo
                }
                video.setVideoPath(file.path)
                video.setOnPreparedListener { player ->
                    if (myToken != token) return@setOnPreparedListener
                    player.isLooping = false
                    if (!paused) video.start()
                    startTimer(player.duration.toLong().coerceAtLeast(1000L))
                }
            }
        } else {
            video.stopPlayback()
            video.visibility = View.GONE
            photo.visibility = View.VISIBLE
            photo.setImageDrawable(null)
            StoryStore.loadImage(story) { bitmap ->
                if (myToken != token) return@loadImage
                photo.setImageBitmap(bitmap)
                startTimer(PHOTO_TIME)
            }
        }
    }

    private fun startTimer(duration: Long) {
        stopTimer()
        val bar = ValueAnimator.ofFloat(0f, 1f)
        bar.duration = duration
        bar.interpolator = LinearInterpolator()
        bar.addUpdateListener { setProgress(index, it.animatedValue as Float) }
        bar.addListener(object : AnimatorListenerAdapter() {
            override fun onAnimationEnd(animation: Animator) = next()
        })
        animator = bar
        bar.start()
        if (paused) bar.pause()
    }

    private fun stopTimer() {
        animator?.removeAllListeners()
        animator?.cancel()
        animator = null
    }

    // One dim track per story with a white fill inside it
    private fun buildBars() {
        bars.removeAllViews()
        val context = bars.context
        val gap = (4 * context.resources.displayMetrics.density).toInt()
        for (i in stories.indices) {
            val track = FrameLayout(context)
            track.setBackgroundResource(R.drawable.bg_pill)
            track.backgroundTintList = ContextCompat.getColorStateList(context, R.color.story_bar_dim)
            val fill = View(context)
            fill.setBackgroundResource(R.drawable.bg_pill)
            fill.pivotX = 0f
            track.addView(fill, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            val params = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
            if (i > 0) params.marginStart = gap
            bars.addView(track, params)
        }
    }

    // Stories before the current one are full, the current one is part-filled, the rest are empty
    private fun setProgress(position: Int, progress: Float) {
        for (i in 0 until bars.childCount) {
            val fill = (bars.getChildAt(i) as FrameLayout).getChildAt(0)
            fill.scaleX = when {
                i < position -> 1f
                i == position -> progress
                else -> 0f
            }
        }
    }
}
