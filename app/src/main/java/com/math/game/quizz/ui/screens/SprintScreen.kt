package com.math.game.quizz.ui.screens

import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.data.GameMode
import com.math.game.quizz.engine.Operation
import com.math.game.quizz.game.Phase
import com.math.game.quizz.game.SprintConfig
import com.math.game.quizz.game.SprintGame
import com.math.game.quizz.game.SprintState
import com.math.game.quizz.ui.OnEach
import com.math.game.quizz.ui.components.NumberPad
import com.math.game.quizz.ui.components.QuestionCard
import com.math.game.quizz.ui.components.ResultSummary
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.StatTile
import com.math.game.quizz.ui.components.TimerBar
import com.math.game.quizz.ui.components.formatMs
import com.math.game.quizz.ui.components.formatPercent
import com.math.game.quizz.ui.containerViewModel
import com.math.game.quizz.ui.rememberAnswerFeedback
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

fun parseOps(ops: String): Set<Operation> =
    ops.split(',').mapNotNull { name -> Operation.entries.firstOrNull { it.name == name.trim() } }.toSet()
        .ifEmpty { Operation.entries.toSet() }

class SprintViewModel(
    private val c: AppContainer,
    private val level: Int,
    private val practice: Boolean,
    private val ops: Set<Operation>,
) : ViewModel() {
    private var adaptiveSetting = true
    private val _game = MutableStateFlow(newGame(adaptive = true))
    val game: StateFlow<SprintGame> = _game.asStateFlow()
    private val _best = MutableStateFlow<Int?>(null)
    val previousBest: StateFlow<Int?> = _best.asStateFlow()

    init {
        viewModelScope.launch {
            adaptiveSetting = c.settings.settings.first().adaptive
            if (!adaptiveSetting && _game.value.state.value.phase == Phase.READY) _game.value = newGame(adaptive = false)
        }
    }

    private fun newGame(adaptive: Boolean): SprintGame {
        val config = SprintConfig(
            startLevel = level,
            operations = ops,
            adaptive = adaptive && !practice,
            durationMs = if (practice) null else 60_000,
            moveOnWrong = practice,
        )
        return SprintGame(config, viewModelScope).also { g ->
            g.onFinished = { _ ->
                val mode = if (practice) GameMode.PRACTICE else GameMode.SPRINT
                _best.value = c.sessions.best(mode)?.score
                val record = g.toRecord(mode)
                if (record.correct + record.wrong > 0) c.recordSession(record)
            }
        }
    }

    fun restart() {
        _game.value.finishSilently()
        _game.value = newGame(adaptive = adaptiveSetting)
    }

    override fun onCleared() {
        _game.value.finishSilently()
    }

    private fun SprintGame.finishSilently() {
        onFinished = null
        finish()
    }
}

@Composable
fun SprintScreen(level: Int, practice: Boolean, ops: String, onBack: () -> Unit) {
    val vm = containerViewModel(key = "sprint-$practice-$level-$ops") { SprintViewModel(it, level, practice, parseOps(ops)) }
    val game by vm.game.collectAsStateWithLifecycle()
    val state by game.state.collectAsStateWithLifecycle()
    val best by vm.previousBest.collectAsStateWithLifecycle()
    val feedback = rememberAnswerFeedback()
    OnEach(state.feedback) { feedback(it.correct) }

    ScreenScaffold(if (practice) "Practice" else "Sprint", onBack = onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            when (state.phase) {
                Phase.READY -> ReadyPanel(
                    title = if (practice) "Practice" else "Sprint",
                    text = if (practice) "No timer. A wrong answer shows the right one and moves on. Tap Finish when you're done."
                    else "60 seconds. The answer checks itself as you type. A wrong answer stays until you get it or skip.",
                    onStart = game::start,
                )
                Phase.RUNNING -> SprintPlay(
                    state = state,
                    practice = practice,
                    onDigit = game::digit,
                    onBackspace = game::backspace,
                    onSkip = game::skip,
                    onFinish = game::finish,
                )
                Phase.FINISHED -> ResultSummary(
                    title = if (practice) "Practice done" else "Time's up",
                    subtitle = if (!practice && best != null && state.score > best!!) "New personal best" else null,
                    stats = listOf(
                        "Score" to "${state.score}",
                        "Correct" to "${state.correct}",
                        "Accuracy" to formatPercent(if (state.correct + state.wrong == 0) 0.0 else state.correct.toDouble() / (state.correct + state.wrong)),
                        "Avg time" to formatMs(state.avgMs),
                        "Level reached" to "${state.level}",
                        "Missed" to "${state.wrong}",
                    ),
                    onPlayAgain = vm::restart,
                    onDone = onBack,
                )
            }
        }
    }
}

@Composable
fun ReadyPanel(title: String, text: String, onStart: () -> Unit, buttonLabel: String = "Start") {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(32.dp))
        Button(onClick = onStart, modifier = Modifier.fillMaxWidth().height(56.dp)) { Text(buttonLabel) }
    }
}

@Composable
fun SprintPlay(
    state: SprintState,
    practice: Boolean,
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    onSkip: () -> Unit,
    onFinish: (() -> Unit)?,
    header: @Composable () -> Unit = {},
) {
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        header()
        val left = state.timeLeftMs
        val total = state.durationMs
        if (left != null && total != null) TimerBar(left, total)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Score", "${state.score}", Modifier.weight(1f))
            StatTile("Correct", "${state.correct}", Modifier.weight(1f))
            StatTile("Level", "${state.level}", Modifier.weight(1f))
        }
        val hint = state.feedback?.reveal?.let { "Answer was $it" }
        QuestionCard(state.question?.text ?: "", state.input, state.feedback, hint = hint)
        Spacer(Modifier.weight(1f))
        NumberPad(onDigit = onDigit, onBackspace = onBackspace, onSkip = onSkip)
        if (practice && onFinish != null) {
            TextButton(onClick = onFinish, modifier = Modifier.align(Alignment.CenterHorizontally)) { Text("Finish") }
        }
    }
}
