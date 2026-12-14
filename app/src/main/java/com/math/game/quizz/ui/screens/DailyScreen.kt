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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.math.game.quizz.data.Days
import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.SessionRecord
import com.math.game.quizz.engine.DailySeed
import com.math.game.quizz.engine.GridDifficulty
import com.math.game.quizz.engine.StreakLogic
import com.math.game.quizz.game.GridGame
import com.math.game.quizz.game.Phase
import com.math.game.quizz.game.RecallGame
import com.math.game.quizz.game.RecallPhase
import com.math.game.quizz.game.SprintConfig
import com.math.game.quizz.game.SprintGame
import com.math.game.quizz.ui.OnEach
import com.math.game.quizz.ui.components.ResultSummary
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.containerViewModel
import com.math.game.quizz.ui.rememberAnswerFeedback
import com.math.game.quizz.widget.StreakWidget
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class DailyStep { INTRO, SPRINT, GRID, RECALL, DONE }

data class DailyUiState(
    val step: DailyStep = DailyStep.INTRO,
    val alreadyDone: Boolean = false,
    val counts: Boolean = true,
    val sprintScore: Int = 0,
    val gridScore: Int = 0,
    val recallScore: Int = 0,
    val streak: Int = 0,
    val newBest: Boolean = false,
) {
    val total get() = sprintScore + gridScore + recallScore
}

/**
 * Three rounds built from today's date, so everyone gets the same questions:
 * a 45-second sprint, a medium grid puzzle, and a three-round recall.
 */
class DailyViewModel(private val c: AppContainer) : ViewModel() {
    private val today = Days.today()
    private val _state = MutableStateFlow(DailyUiState())
    val state: StateFlow<DailyUiState> = _state.asStateFlow()
    private var level = 3

    var sprint: SprintGame? = null; private set
    var grid: GridGame? = null; private set
    var recall: RecallGame? = null; private set

    init {
        viewModelScope.launch {
            level = c.settings.settings.first().preferredLevel
            val streak = c.settings.streak.first()
            val done = StreakLogic.doneToday(streak, today)
            _state.update { it.copy(alreadyDone = done, counts = !done, streak = StreakLogic.displayed(streak, today)) }
        }
    }

    fun begin() {
        sprint = SprintGame(
            SprintConfig(startLevel = level, seed = DailySeed.forDay(today, 0), adaptive = false, durationMs = 45_000),
            viewModelScope,
        ).also { g ->
            g.onFinished = { _ -> _state.update { it.copy(sprintScore = g.state.value.score, step = DailyStep.GRID) }; startGrid() }
        }
        _state.update { it.copy(step = DailyStep.SPRINT) }
        sprint?.start()
    }

    private fun startGrid() {
        grid = GridGame(GridDifficulty.MEDIUM, DailySeed.forDay(today, 1), viewModelScope).also { g ->
            g.onFinished = { record -> _state.update { it.copy(gridScore = record.score, step = DailyStep.RECALL) } }
            g.start()
        }
    }

    fun startRecall() {
        recall = RecallGame(level, DailySeed.forDay(today, 2), viewModelScope, rounds = 3, adaptive = false).also { g ->
            g.onFinished = { record -> _state.update { it.copy(recallScore = record.score) }; complete() }
            g.start()
        }
    }

    private fun complete() {
        viewModelScope.launch {
            val s = _state.value
            if (s.counts) {
                val previousBest = c.sessions.best(GameMode.DAILY)?.score ?: 0
                val streak = c.settings.completeDaily(today)
                val sprintState = sprint?.state?.value
                c.recordSession(
                    SessionRecord(
                        id = UUID.randomUUID().toString(), mode = GameMode.DAILY, startedAt = System.currentTimeMillis(),
                        durationMs = 0, correct = sprintState?.correct ?: 0, wrong = sprintState?.wrong ?: 0,
                        score = s.total, level = level, avgMs = sprintState?.avgMs ?: 0, perOp = sprintState?.perOp ?: emptyMap(),
                    ),
                    day = Days.iso(today),
                )
                StreakWidget.refresh(c.context)
                _state.update { it.copy(step = DailyStep.DONE, streak = streak.current, newBest = s.total > previousBest) }
            } else {
                _state.update { it.copy(step = DailyStep.DONE) }
            }
        }
    }
}

@Composable
fun DailyScreen(onBack: () -> Unit) {
    val vm = containerViewModel { DailyViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val feedback = rememberAnswerFeedback()

    ScreenScaffold("Daily Workout", onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (state.step != DailyStep.INTRO && state.step != DailyStep.DONE) {
                val index = state.step.ordinal // SPRINT=1, GRID=2, RECALL=3
                Column(Modifier.padding(horizontal = 16.dp)) {
                    Text("Round $index of 3", style = MaterialTheme.typography.labelLarge)
                    LinearProgressIndicator(progress = { index / 3f }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
                }
            }
            Box(Modifier.weight(1f)) {
                when (state.step) {
                    DailyStep.INTRO -> ReadyPanel(
                        title = if (state.alreadyDone) "Done for today" else "Today's workout",
                        text = if (state.alreadyDone) "Your streak is ${state.streak} days. You can play again, but it won't change your score or streak."
                        else "Three short rounds: a 45-second sprint, a grid puzzle and a recall round. Everyone gets the same questions today.",
                        onStart = vm::begin,
                        buttonLabel = if (state.alreadyDone) "Play again for fun" else "Start",
                    )
                    DailyStep.SPRINT -> vm.sprint?.let { game ->
                        val s by game.state.collectAsStateWithLifecycle()
                        OnEach(s.feedback) { feedback(it.correct) }
                        if (s.phase == Phase.RUNNING) {
                            SprintPlay(s, practice = false, onDigit = game::digit, onBackspace = game::backspace, onSkip = game::skip, onFinish = null)
                        }
                    }
                    DailyStep.GRID -> vm.grid?.let { game ->
                        val s by game.state.collectAsStateWithLifecycle()
                        game.onAnswer = feedback
                        GridPlay(s, game::select, game::place, game::clear)
                    }
                    DailyStep.RECALL -> {
                        val game = vm.recall
                        if (game == null) {
                            ReadyPanel("Last round: Recall", "Numbers flash one at a time. Type their total. Three rounds.", vm::startRecall)
                        } else {
                            val s by game.state.collectAsStateWithLifecycle()
                            game.onAnswer = feedback
                            if (s.phase != RecallPhase.FINISHED && s.phase != RecallPhase.READY) {
                                RecallPlay(s, game::digit, game::backspace, game::submit, game::next)
                            }
                        }
                    }
                    DailyStep.DONE -> ResultSummary(
                        title = if (state.counts) "Workout complete" else "Replay finished",
                        subtitle = when {
                            !state.counts -> "This replay doesn't count toward today."
                            state.newBest -> "New best daily score. Streak: ${state.streak} days"
                            else -> "Streak: ${state.streak} days"
                        },
                        stats = listOf(
                            "Total" to "${state.total}",
                            "Sprint" to "${state.sprintScore}",
                            "Grid" to "${state.gridScore}",
                            "Recall" to "${state.recallScore}",
                        ),
                        onPlayAgain = null,
                        onDone = onBack,
                    )
                }
            }
        }
    }
}
