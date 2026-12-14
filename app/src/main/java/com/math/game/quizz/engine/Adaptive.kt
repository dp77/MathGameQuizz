package com.math.game.quizz.engine

/**
 * Moves the level up after three quick correct answers in a row, and down after
 * two misses among the last four answers.
 */
class AdaptiveDifficulty(startLevel: Int, private val enabled: Boolean = true) {
    var level: Int = startLevel.clampLevel()
        private set

    private var quickStreak = 0
    private val recent = ArrayDeque<Boolean>()

    /** Target answer time for a level: slower is allowed as numbers get bigger. */
    fun targetMs(level: Int = this.level): Long = 2_000L + level * 600L

    fun record(correct: Boolean, elapsedMs: Long) {
        if (!enabled) return
        recent.addLast(correct)
        if (recent.size > 4) recent.removeFirst()
        if (correct && elapsedMs <= targetMs()) {
            quickStreak++
            if (quickStreak >= 3 && level < MAX_LEVEL) {
                level++
                quickStreak = 0
                recent.clear()
            }
        } else {
            quickStreak = 0
            if (recent.count { !it } >= 2 && level > MIN_LEVEL) {
                level--
                recent.clear()
            }
        }
    }
}

object Scoring {
    /** 10 points per correct answer, plus up to 10 for speed, scaled up a little with level. */
    fun points(level: Int, elapsedMs: Long): Int {
        val speedBonus = ((3_000L - elapsedMs).coerceAtLeast(0L) / 300L).toInt()
        val levelFactor = 1.0 + (level.clampLevel() - 1) * 0.1
        return ((10 + speedBonus) * levelFactor).toInt()
    }
}

object Elo {
    const val DEFAULT_RATING = 1000
    private const val K = 32.0

    fun expected(rating: Int, opponent: Int): Double =
        1.0 / (1.0 + Math.pow(10.0, (opponent - rating) / 400.0))

    /** [score] is 1.0 for a win, 0.5 for a draw and 0.0 for a loss. */
    fun update(rating: Int, opponent: Int, score: Double): Int =
        (rating + K * (score - expected(rating, opponent))).let { Math.round(it).toInt() }
            .coerceAtLeast(100)

    /** Level that suits a rating, used to pick question difficulty for duels. */
    fun levelFor(rating: Int): Int = ((rating - 600) / 150).clampLevel()
}
