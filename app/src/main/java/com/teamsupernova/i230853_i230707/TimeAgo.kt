package com.teamsupernova.i230853_i230707

import android.content.Context
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/*
  Short "how long ago" labels: now, 5m, 2h, 3d, 1w, then a date like "12 Oct".
 */
object TimeAgo {

    private const val MINUTE = 60_000L
    private const val HOUR = 60 * MINUTE
    private const val DAY = 24 * HOUR
    private const val WEEK = 7 * DAY

    fun short(context: Context, time: Long): String {
        val diff = System.currentTimeMillis() - time
        return when {
            diff < MINUTE -> context.getString(R.string.ago_now)
            diff < HOUR -> context.getString(R.string.ago_minutes, diff / MINUTE)
            diff < DAY -> context.getString(R.string.ago_hours, diff / HOUR)
            diff < WEEK -> context.getString(R.string.ago_days, diff / DAY)
            diff < 5 * WEEK -> context.getString(R.string.ago_weeks, diff / WEEK)
            else -> SimpleDateFormat("d MMM", Locale.US).format(Date(time))
        }
    }
}