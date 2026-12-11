package com.math.game.quizz.engine

import kotlin.random.Random

/** Numbers are flashed one at a time; the player enters their total. */
data class RecallRound(val numbers: List<Int>, val showMs: Long) {
    val answer: Int get() = numbers.sum()
}

object RecallGenerator {
    fun round(level: Int, random: Random): RecallRound {
        val lvl = level.clampLevel()
        val count = 3 + lvl / 2
        val range = when {
            lvl <= 3 -> 1..9
            lvl <= 7 -> 10..99
            else -> 100..999
        }
        val showMs = (1_200L - lvl * 70L).coerceAtLeast(450L)
        return RecallRound(List(count) { random.nextInt(range.first, range.last + 1) }, showMs)
    }
}

/** A simulated duel opponent whose speed and accuracy follow its rating. */
class BotOpponent(val rating: Int, seed: Long) {
    private val random = Random(seed)

    val accuracy: Double get() = (0.75 + (rating - 1000) / 2000.0).coerceIn(0.6, 0.98)
    val meanMs: Double get() = (4_000.0 - (rating - 800) * 2.5).coerceIn(900.0, 6_000.0)

    data class Answer(val delayMs: Long, val correct: Boolean)

    fun nextAnswer(): Answer {
        val jitter = 0.6 + random.nextDouble() * 0.8 // 60%..140% of the mean
        return Answer((meanMs * jitter).toLong(), random.nextDouble() < accuracy)
    }
}
