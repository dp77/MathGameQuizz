package com.math.game.quizz.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.game.RecallGame
import com.math.game.quizz.game.RecallPhase
import com.math.game.quizz.game.RecallState
import com.math.game.quizz.ui.components.NumberPad
import com.math.game.quizz.ui.components.ResultSummary
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.StatTile
import com.math.game.quizz.ui.containerViewModel
import com.math.game.quizz.ui.rememberAnswerFeedback
import com.math.game.quizz.ui.theme.Correct
import com.math.game.quizz.ui.theme.Wrong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class RecallViewModel(private val c: AppContainer, private val level: Int) : ViewModel() {
    private val _game = MutableStateFlow(newGame())
    val game: StateFlow<RecallGame> = _game.asStateFlow()

    private fun newGame() = RecallGame(level, System.nanoTime(), viewModelScope).also { g ->
        g.onFinished = { c.recordSession(it) }
    }

    fun restart() { _game.value = newGame() }
}

@Composable
fun RecallScreen(level: Int, onBack: () -> Unit) {
    val vm = containerViewModel(key = "recall-$level") { RecallViewModel(it, level) }
    val game by vm.game.collectAsStateWithLifecycle()
    val state by game.state.collectAsStateWithLifecycle()
    game.onAnswer = rememberAnswerFeedback()

    ScreenScaffold("Recall", onBack) { padding ->
        Box(Modifier.padding(padding)) {
            when (state.phase) {
                RecallPhase.READY -> ReadyPanel(
                    "Recall",
                    "Numbers appear one at a time. Add them up in your head, then type the total. Five rounds; it gets harder when you're right.",
                    game::start,
                )
                RecallPhase.FINISHED -> ResultSummary(
                    title = "Recall done",
                    stats = listOf(
                        "Score" to "${state.score}",
                        "Right" to "${state.correct} of ${state.rounds}",
                        "Level reached" to "${state.level}",
                    ),
                    onPlayAgain = vm::restart,
                    onDone = onBack,
                )
                else -> RecallPlay(state, game::digit, game::backspace, game::submit, game::next)
            }
        }
    }
}

@Composable
fun RecallPlay(
    state: RecallState,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onSubmit: () -> Unit,
    onNext: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Round", "${state.round} / ${state.rounds}", Modifier.weight(1f))
            StatTile("Level", "${state.level}", Modifier.weight(1f))
            StatTile("Score", "${state.score}", Modifier.weight(1f))
        }
        Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            when (state.phase) {
                RecallPhase.SHOWING -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(state.shown?.toString() ?: "", fontSize = 96.sp, fontWeight = FontWeight.Bold)
                    Text("${state.shownIndex + 1} of ${state.count}", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                RecallPhase.ANSWERING -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Total?", style = MaterialTheme.typography.titleLarge)
                    Text(state.input.ifEmpty { "?" }, fontSize = 56.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                }
                RecallPhase.REVEAL -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        if (state.lastCorrect == true) "Correct" else "Not quite",
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (state.lastCorrect == true) Correct else Wrong,
                    )
                    Text("The total was ${state.lastAnswer}", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(16.dp))
                    Button(onClick = onNext) { Text(if (state.round >= state.rounds) "See results" else "Next round") }
                }
                else -> Unit
            }
        }
        if (state.phase == RecallPhase.ANSWERING) {
            NumberPad(onDigit = onDigit, onBackspace = onBackspace, onEnter = onSubmit)
        }
    }
}
