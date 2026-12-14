package com.math.game.quizz.data

import com.math.game.quizz.engine.Operation
import kotlinx.serialization.Serializable

@Serializable
enum class GameMode(val label: String, val apiName: String?) {
    SPRINT("Sprint", "sprint"),
    PRACTICE("Practice", null),
    DAILY("Daily Workout", "daily"),
    GRID("Grid Puzzle", "grid"),
    RECALL("Recall", "recall"),
    BOT_DUEL("Duel vs Bot", null),
    ONLINE_DUEL("Online Duel", null),
}

@Serializable
data class OpStat(val correct: Int = 0, val wrong: Int = 0, val totalMs: Long = 0) {
    val answered get() = correct + wrong
    val accuracy get() = if (answered == 0) 0.0 else correct.toDouble() / answered
    val avgMs get() = if (correct == 0) 0L else totalMs / correct

    operator fun plus(o: OpStat) = OpStat(correct + o.correct, wrong + o.wrong, totalMs + o.totalMs)
}

@Serializable
data class SessionRecord(
    val id: String,
    val mode: GameMode,
    val startedAt: Long,
    val durationMs: Long,
    val correct: Int,
    val wrong: Int,
    val score: Int,
    val level: Int,
    val avgMs: Long,
    val perOp: Map<Operation, OpStat> = emptyMap(),
    /** For duels: "win", "loss" or "draw". */
    val outcome: String? = null,
) {
    val accuracy get() = if (correct + wrong == 0) 0.0 else correct.toDouble() / (correct + wrong)
}

data class Settings(
    val soundOn: Boolean = true,
    val hapticsOn: Boolean = true,
    val reminderOn: Boolean = false,
    val reminderHour: Int = 19,
    val preferredLevel: Int = 3,
    val adaptive: Boolean = true,
    val onboarded: Boolean = false,
)

data class Account(val userId: String, val username: String, val token: String)
