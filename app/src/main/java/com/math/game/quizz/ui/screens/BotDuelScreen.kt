package com.math.game.quizz.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.game.BotDuelGame
import com.math.game.quizz.game.Phase
import com.math.game.quizz.ui.OnEach
import com.math.game.quizz.ui.components.Countdown
import com.math.game.quizz.ui.components.RaceBars
import com.math.game.quizz.ui.components.ResultSummary
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.containerViewModel
import com.math.game.quizz.ui.rememberAnswerFeedback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BotDuelViewModel(private val c: AppContainer) : ViewModel() {
    private val _game = MutableStateFlow<BotDuelGame?>(null)
    val game: StateFlow<BotDuelGame?> = _game.asStateFlow()

    init { newGame() }

    fun newGame() {
        _game.value?.quit()
        viewModelScope.launch {
            val rating = c.settings.botRating.first()
            _game.value = BotDuelGame(rating, System.nanoTime(), viewModelScope).also { g ->
                g.onFinished = { record, newRating ->
                    viewModelScope.launch { c.settings.setBotRating(newRating) }
                    c.recordSession(record)
                }
            }
        }
    }

    override fun onCleared() {
        _game.value?.let { it.onFinished = null; it.quit() }
    }
}

@Composable
fun BotDuelScreen(onBack: () -> Unit) {
    val vm = containerViewModel { BotDuelViewModel(it) }
    val game by vm.game.collectAsStateWithLifecycle()
    val feedback = rememberAnswerFeedback()

    ScreenScaffold("Duel vs Bot", onBack) { padding ->
        val g = game ?: return@ScreenScaffold
        val duel by g.state.collectAsStateWithLifecycle()
        val sprint by g.sprint.state.collectAsStateWithLifecycle()
        OnEach(sprint.feedback) { feedback(it.correct) }
        Box(Modifier.padding(padding)) {
            when {
                duel.outcome != null -> ResultSummary(
                    title = when (duel.outcome) { "win" -> "You won"; "loss" -> "${duel.botName} won"; else -> "It's a draw" },
                    subtitle = "Rating ${duel.ratingBefore} → ${duel.ratingAfter}",
                    stats = listOf(
                        "You" to "${sprint.correct}",
                        duel.botName to "${duel.botCorrect}",
                        "Score" to "${sprint.score}",
                        "Bot rating" to "${duel.botRating}",
                    ),
                    onPlayAgain = vm::newGame,
                    onDone = onBack,
                )
                duel.countdown == null -> ReadyPanel(
                    "Duel vs ${duel.botName}",
                    "A 60-second race against a bot rated ${duel.botRating}. Most correct answers wins. Your rating is ${duel.ratingBefore}.",
                    g::start,
                )
                duel.countdown!! > 0 || sprint.phase == Phase.READY -> Countdown(duel.countdown ?: 0)
                else -> SprintPlay(
                    sprint, practice = false,
                    onDigit = g.sprint::digit, onBackspace = g.sprint::backspace, onSkip = g.sprint::skip, onFinish = null,
                    header = { RaceBars("You", sprint.correct, duel.botName, duel.botCorrect) },
                )
            }
        }
    }
}
