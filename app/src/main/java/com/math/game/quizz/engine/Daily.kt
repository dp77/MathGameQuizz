package com.math.game.quizz.engine

import kotlinx.serialization.Serializable

object DailySeed {
    /** Same seed for every player on the same calendar day. [epochDay] is LocalDate.toEpochDay(). */
    fun forDay(epochDay: Long, round: Int = 0): Long = epochDay * 1_000_003L + round * 7_919L + 42L
}

@Serializable
data class StreakState(
    val current: Int = 0,
    val best: Int = 0,
    val lastCompletedDay: Long? = null,
    val freezes: Int = 0,
    val daysTowardFreeze: Int = 0,
)

/**
 * Daily streak rules:
 * - Finishing the Daily Workout on consecutive days grows the streak.
 * - Every 7 days completed in a row earns a streak freeze (at most [MAX_FREEZES]).
 * - Missed days are covered by freezes when there are enough; otherwise the streak restarts.
 */
object StreakLogic {
    const val MAX_FREEZES = 2
    const val DAYS_PER_FREEZE = 7

    fun onWorkoutCompleted(state: StreakState, today: Long): StreakState {
        val last = state.lastCompletedDay
        if (last == today) return state
        var freezes = state.freezes
        val continued = when {
            last == null -> false
            last == today - 1 -> true
            last < today -> {
                val missed = (today - last - 1).toInt()
                if (missed <= freezes) { freezes -= missed; true } else false
            }
            else -> false // clock moved backwards; start again
        }
        val current = if (continued) state.current + 1 else 1
        var toward = if (continued) state.daysTowardFreeze + 1 else 1
        if (toward >= DAYS_PER_FREEZE) {
            toward = 0
            freezes = (freezes + 1).coerceAtMost(MAX_FREEZES)
        }
        return StreakState(
            current = current,
            best = maxOf(state.best, current),
            lastCompletedDay = today,
            freezes = freezes,
            daysTowardFreeze = toward,
        )
    }

    /** The streak as it should be shown today, without spending anything. */
    fun displayed(state: StreakState, today: Long): Int {
        val last = state.lastCompletedDay ?: return 0
        val missed = today - last - 1
        return if (missed <= state.freezes) state.current else 0
    }

    fun doneToday(state: StreakState, today: Long) = state.lastCompletedDay == today
}
