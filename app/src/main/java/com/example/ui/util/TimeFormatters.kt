package com.example.ui.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TimeFormatters {
    private val timeFormat = SimpleDateFormat("hh:mm a", Locale.getDefault())
    private val tvClockFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val tvDateFormat = SimpleDateFormat("EEE, d MMM", Locale.getDefault())
    private val slipDateTimeFormat = SimpleDateFormat("d MMM yyyy · hh:mm a", Locale.getDefault())

    fun formatShortTime(millis: Long): String = timeFormat.format(Date(millis))

    fun formatTvClock(millis: Long): String = tvClockFormat.format(Date(millis))

    fun formatTvDate(millis: Long): String = tvDateFormat.format(Date(millis))

    fun formatSlipDateTime(millis: Long): String = slipDateTimeFormat.format(Date(millis))

    fun formatElapsedAgo(fromMillis: Long, nowMillis: Long): String {
        val diffSec = ((nowMillis - fromMillis) / 1000L).coerceAtLeast(0L)
        return when {
            diffSec < 10 -> "just now"
            diffSec < 60 -> "$diffSec sec ago"
            diffSec < 3600 -> {
                val mins = diffSec / 60
                if (mins == 1L) "1 min ago" else "$mins min ago"
            }
            else -> {
                val hrs = diffSec / 3600
                if (hrs == 1L) "1 hr ago" else "$hrs hr ago"
            }
        }
    }

    fun formatWaitDuration(issuedMillis: Long, nowMillis: Long): String {
        val diffMin = ((nowMillis - issuedMillis) / 60_000L).coerceAtLeast(0L)
        return when {
            diffMin < 1 -> "<1m wait"
            diffMin < 60 -> "${diffMin}m wait"
            else -> "${diffMin / 60}h ${diffMin % 60}m wait"
        }
    }
}
