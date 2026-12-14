package com.math.game.quizz.data

import java.util.Calendar
import java.util.TimeZone

/** Calendar-day helpers that work on API 24 without java.time desugaring. */
object Days {
    private const val DAY_MS = 86_400_000L

    /** Days since 1970-01-01 in the device's local time zone. */
    fun today(nowMs: Long = System.currentTimeMillis(), zone: TimeZone = TimeZone.getDefault()): Long =
        Math.floorDiv(nowMs + zone.getOffset(nowMs), DAY_MS)

    /** "YYYY-MM-DD" for an epoch day. */
    fun iso(epochDay: Long): String {
        val c = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply { timeInMillis = epochDay * DAY_MS }
        return "%04d-%02d-%02d".format(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }
}
