package com.math.game.quizz.engine

import kotlinx.serialization.Serializable
import kotlin.random.Random

@Serializable
enum class Operation(val symbol: String, val label: String) {
    ADD("+", "Addition"),
    SUBTRACT("−", "Subtraction"),
    MULTIPLY("×", "Multiplication"),
    DIVIDE("÷", "Division");

    fun apply(a: Int, b: Int): Int = when (this) {
        ADD -> a + b
        SUBTRACT -> a - b
        MULTIPLY -> a * b
        DIVIDE -> a / b
    }
}

@Serializable
data class Question(
    val left: Int,
    val right: Int,
    val op: Operation,
    val answer: Int,
) {
    val text: String get() = "$left ${op.symbol} $right"

    /** Number of characters the answer takes; the keypad auto-checks once this many are typed. */
    val answerLength: Int get() = answer.toString().length
}

/** Difficulty levels run from [MIN_LEVEL] (single digits) to [MAX_LEVEL] (four-digit sums, big products). */
const val MIN_LEVEL = 1
const val MAX_LEVEL = 10

fun Int.clampLevel(): Int = coerceIn(MIN_LEVEL, MAX_LEVEL)

/**
 * Produces arithmetic questions. The same seed always produces the same sequence for the same
 * calls, which the Daily Workout relies on so every player gets the same questions.
 * Answers are always whole, non-negative numbers.
 */
class QuestionGenerator(
    seed: Long,
    private val operations: Set<Operation> = Operation.entries.toSet(),
) {
    init {
        require(operations.isNotEmpty()) { "At least one operation is needed" }
    }

    private val random = Random(seed)
    private val opList = operations.sortedBy { it.ordinal }
    private var last: Question? = null

    fun next(level: Int): Question {
        val lvl = level.clampLevel()
        var q: Question
        var tries = 0
        do {
            val op = opList[random.nextInt(opList.size)]
            q = generate(op, lvl)
            tries++
        } while (q == last && tries < 5)
        last = q
        return q
    }

    private fun generate(op: Operation, level: Int): Question = when (op) {
        Operation.ADD -> {
            val (lo, hi) = addRange(level)
            val a = random.nextInt(lo, hi + 1)
            val b = random.nextInt(lo, hi + 1)
            Question(a, b, op, a + b)
        }
        Operation.SUBTRACT -> {
            val (lo, hi) = addRange(level)
            val a = random.nextInt(lo, hi + 1)
            val b = random.nextInt(lo, hi + 1)
            val big = maxOf(a, b)
            val small = minOf(a, b)
            Question(big, small, op, big - small)
        }
        Operation.MULTIPLY -> {
            val (a, b) = factors(level)
            Question(a, b, op, a * b)
        }
        Operation.DIVIDE -> {
            val (divisor, quotient) = factors(level)
            Question(divisor * quotient, divisor, op, quotient)
        }
    }

    private fun addRange(level: Int): Pair<Int, Int> = when (level) {
        1 -> 1 to 9
        2 -> 2 to 20
        3 -> 10 to 50
        4 -> 10 to 99
        5 -> 20 to 199
        6 -> 50 to 499
        7 -> 100 to 999
        8 -> 200 to 2499
        9 -> 500 to 4999
        else -> 1000 to 9999
    }

    /** Returns (bigger factor, smaller factor); the smaller one is used as the divisor. */
    private fun factors(level: Int): Pair<Int, Int> {
        val (aRange, bRange) = when (level) {
            1 -> (1..5) to (1..5)
            2 -> (2..9) to (2..9)
            3 -> (2..12) to (2..12)
            4 -> (2..20) to (2..9)
            5 -> (11..30) to (3..12)
            6 -> (11..50) to (6..20)
            7 -> (21..99) to (6..20)
            8 -> (21..99) to (11..30)
            9 -> (101..300) to (6..20)
            else -> (101..999) to (11..50)
        }
        val a = random.nextInt(aRange.first, aRange.last + 1)
        val b = random.nextInt(bRange.first, bRange.last + 1)
        return a to b
    }
}
