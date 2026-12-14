package com.math.game.quizz.game

import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.SessionRecord
import com.math.game.quizz.engine.BotOpponent
import com.math.game.quizz.engine.Elo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

data class BotDuelState(
    val botRating: Int,
    val botName: String,
    val botCorrect: Int = 0,
    val countdown: Int? = null,
    val outcome: String? = null,
    val ratingBefore: Int = 0,
    val ratingAfter: Int = 0,
)

/**
 * 60-second race against a simulated opponent. The player plays a normal Sprint (fixed level from
 * their rating, no adaptive change); the bot answers on its own clock. Most correct answers wins.
 */
class BotDuelGame(
    private val playerRating: Int,
    seed: Long,
    private val scope: CoroutineScope,
    clock: Clock = Clock.System,
) {
    private val bot = BotOpponent(
        rating = (playerRating + ((seed % 201) - 100)).toInt().coerceAtLeast(400),
        seed = seed,
    )
    val sprint = SprintGame(
        SprintConfig(startLevel = Elo.levelFor(playerRating), seed = seed, adaptive = false, durationMs = 60_000),
        scope, clock,
    )
    private val _state = MutableStateFlow(BotDuelState(bot.rating, BOT_NAMES[(seed % BOT_NAMES.size).toInt().let { if (it < 0) -it else it }], ratingBefore = playerRating))
    val state: StateFlow<BotDuelState> = _state.asStateFlow()
    var onFinished: ((SessionRecord, Int) -> Unit)? = null

    fun start() {
        if (_state.value.countdown != null || sprint.state.value.phase != Phase.READY) return
        scope.launch {
            for (n in 3 downTo 1) {
                _state.update { it.copy(countdown = n) }
                delay(1_000)
            }
            _state.update { it.copy(countdown = 0) }
            sprint.onFinished = { finish() }
            sprint.start()
            while (isActive && sprint.state.value.phase == Phase.RUNNING) {
                val answer = bot.nextAnswer()
                delay(answer.delayMs)
                if (sprint.state.value.phase != Phase.RUNNING) break
                if (answer.correct) _state.update { it.copy(botCorrect = it.botCorrect + 1) }
            }
        }
    }

    private fun finish() {
        val me = sprint.state.value.correct
        val them = _state.value.botCorrect
        val score = when { me > them -> 1.0; me < them -> 0.0; else -> 0.5 }
        val outcome = when (score) { 1.0 -> "win"; 0.0 -> "loss"; else -> "draw" }
        val after = Elo.update(playerRating, bot.rating, score)
        _state.update { it.copy(outcome = outcome, ratingAfter = after) }
        onFinished?.invoke(sprint.toRecord(GameMode.BOT_DUEL).copy(outcome = outcome), after)
    }

    fun quit() = sprint.finish()

    companion object {
        private val BOT_NAMES = listOf("Abacus", "Quill", "Pixel", "Vector", "Comet", "Nova", "Cipher", "Orbit")
    }
}
