package com.math.game.quizz.ui.screens

import android.content.Intent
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.SessionRecord
import com.math.game.quizz.game.Feedback
import com.math.game.quizz.network.DuelConnection
import com.math.game.quizz.network.DuelEvent
import com.math.game.quizz.network.UserDto
import com.math.game.quizz.ui.OnEach
import com.math.game.quizz.ui.components.CenteredMessage
import com.math.game.quizz.ui.components.Countdown
import com.math.game.quizz.ui.components.NumberPad
import com.math.game.quizz.ui.components.QuestionCard
import com.math.game.quizz.ui.components.RaceBars
import com.math.game.quizz.ui.components.ResultSummary
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.TimerBar
import com.math.game.quizz.ui.containerViewModel
import com.math.game.quizz.ui.rememberAnswerFeedback
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

enum class OnlineStage { NEED_PROFILE, CONNECTING, WAITING, ROOM, COUNTDOWN, PLAYING, FINISHED, ERROR }

data class OnlineDuelState(
    val stage: OnlineStage = OnlineStage.CONNECTING,
    val roomCode: String? = null,
    val opponent: UserDto? = null,
    val me: String = "You",
    val ranked: Boolean = false,
    val countdown: Int = 3,
    val durationMs: Long = 60_000,
    val timeLeftMs: Long = 60_000,
    val questionIndex: Int = -1,
    val questionText: String = "",
    val answerLength: Int = 1,
    val input: String = "",
    val waitingForResult: Boolean = false,
    val feedback: Feedback? = null,
    val you: Int = 0,
    val opponentScore: Int = 0,
    val wrong: Int = 0,
    val result: DuelEvent.Finished? = null,
    val opponentLeft: Boolean = false,
    val error: String? = null,
)

class OnlineDuelViewModel(private val c: AppContainer, private val mode: String, private val code: String) : ViewModel() {
    private val _state = MutableStateFlow(OnlineDuelState())
    val state: StateFlow<OnlineDuelState> = _state.asStateFlow()
    private var connection: DuelConnection? = null
    private var socketJob: Job? = null
    private var clockJob: Job? = null
    private var startedAt = 0L

    init { connect() }

    fun connect() {
        socketJob?.cancel(); clockJob?.cancel(); connection = null
        _state.value = OnlineDuelState()
        socketJob = viewModelScope.launch {
            val account = c.settings.account.first()
            if (account == null) {
                _state.value = OnlineDuelState(stage = OnlineStage.NEED_PROFILE)
                return@launch
            }
            _state.update { it.copy(me = account.username) }
            val url = when (mode) {
                "ranked" -> c.api.duelSocketUrl(account.token, queue = "ranked")
                "host" -> c.api.duelSocketUrl(account.token, room = "new")
                else -> c.api.duelSocketUrl(account.token, room = code.trim().uppercase())
            }
            c.duelSocket.connect(url) { connection = it }.collect { onEvent(it) }
            // Socket closed without a result.
            _state.update { s ->
                if (s.stage == OnlineStage.FINISHED || s.stage == OnlineStage.ERROR) s
                else s.copy(stage = OnlineStage.ERROR, error = "The connection closed.")
            }
        }
    }

    private fun onEvent(e: DuelEvent) {
        when (e) {
            DuelEvent.Connected -> Unit
            DuelEvent.Waiting -> _state.update { it.copy(stage = OnlineStage.WAITING) }
            is DuelEvent.Room -> _state.update { it.copy(stage = OnlineStage.ROOM, roomCode = e.code) }
            is DuelEvent.Matched -> {
                _state.update {
                    it.copy(
                        stage = OnlineStage.COUNTDOWN, opponent = e.opponent, ranked = e.ranked,
                        durationMs = e.durationMs, timeLeftMs = e.durationMs,
                        countdown = ((e.startsInMs + 999) / 1000).toInt(),
                    )
                }
                startClock(e.startsInMs, e.durationMs)
            }
            is DuelEvent.Question -> _state.update {
                it.copy(
                    stage = if (it.stage == OnlineStage.COUNTDOWN) OnlineStage.PLAYING else it.stage,
                    questionIndex = e.index, questionText = e.text, answerLength = e.answerLength,
                    input = "", waitingForResult = false,
                )
            }
            is DuelEvent.AnswerResult -> _state.update {
                if (e.index != it.questionIndex) it
                else it.copy(
                    feedback = Feedback(e.correct, System.nanoTime()),
                    input = "", waitingForResult = false,
                    wrong = it.wrong + if (e.correct) 0 else 1,
                )
            }
            is DuelEvent.Progress -> _state.update { it.copy(you = e.you, opponentScore = e.opponent) }
            is DuelEvent.Finished -> finish(e)
            DuelEvent.OpponentLeft -> _state.update { it.copy(opponentLeft = true) }
            is DuelEvent.Error -> _state.update {
                if (it.stage == OnlineStage.FINISHED) it else it.copy(stage = OnlineStage.ERROR, error = e.message)
            }
            is DuelEvent.Closed -> Unit
        }
    }

    private fun startClock(startsInMs: Long, durationMs: Long) {
        clockJob?.cancel()
        clockJob = viewModelScope.launch {
            var left = startsInMs
            while (left > 0) {
                _state.update { it.copy(countdown = ((left + 999) / 1000).toInt()) }
                val step = minOf(left, 250L); delay(step); left -= step
            }
            startedAt = System.currentTimeMillis()
            _state.update { it.copy(countdown = 0, stage = if (it.stage == OnlineStage.COUNTDOWN) OnlineStage.PLAYING else it.stage) }
            while (true) {
                val remaining = (durationMs - (System.currentTimeMillis() - startedAt)).coerceAtLeast(0)
                _state.update { it.copy(timeLeftMs = remaining) }
                if (remaining == 0L) break
                delay(100)
            }
        }
    }

    private fun finish(e: DuelEvent.Finished) {
        clockJob?.cancel()
        val s = _state.value
        _state.update { it.copy(stage = OnlineStage.FINISHED, result = e, you = e.you, opponentScore = e.opponent, timeLeftMs = 0) }
        val duration = if (startedAt == 0L) 0 else System.currentTimeMillis() - startedAt
        c.recordSession(
            SessionRecord(
                id = UUID.randomUUID().toString(), mode = GameMode.ONLINE_DUEL,
                startedAt = if (startedAt == 0L) System.currentTimeMillis() else startedAt,
                durationMs = duration, correct = e.you, wrong = s.wrong, score = e.you * 10, level = 0,
                avgMs = if (e.you == 0) 0 else duration / e.you, outcome = e.outcome,
            ),
        )
        connection?.close()
    }

    fun digit(d: Int) {
        val s = _state.value
        if (s.stage != OnlineStage.PLAYING || s.waitingForResult || s.input.length >= s.answerLength) return
        val input = s.input + d
        if (input.length == s.answerLength) {
            _state.update { it.copy(input = input, waitingForResult = true) }
            connection?.answer(s.questionIndex, input.toInt())
        } else {
            _state.update { it.copy(input = input) }
        }
    }

    fun backspace() = _state.update { if (it.waitingForResult) it else it.copy(input = it.input.dropLast(1)) }

    fun skip() {
        val s = _state.value
        if (s.stage == OnlineStage.PLAYING && !s.waitingForResult) connection?.skip(s.questionIndex)
    }

    override fun onCleared() {
        connection?.close()
        socketJob?.cancel()
    }
}

@Composable
fun OnlineDuelScreen(mode: String, code: String, onBack: () -> Unit, onNeedProfile: () -> Unit) {
    val vm = containerViewModel(key = "online-$mode-$code") { OnlineDuelViewModel(it, mode, code) }
    val s by vm.state.collectAsStateWithLifecycle()
    val feedback = rememberAnswerFeedback()
    OnEach(s.feedback) { feedback(it.correct) }
    val title = when (mode) { "ranked" -> "Ranked duel"; "host" -> "Duel room"; else -> "Join duel" }

    ScreenScaffold(title, onBack) { padding ->
        Box(Modifier.padding(padding)) {
            when (s.stage) {
                OnlineStage.NEED_PROFILE -> CenteredMessage(
                    "Online duels need a profile so your opponent can see your name.",
                    action = "Create profile" to onNeedProfile,
                )
                OnlineStage.CONNECTING -> Waiting("Connecting…", onCancel = onBack)
                OnlineStage.WAITING -> Waiting("Looking for a player near your rating…", onCancel = onBack)
                OnlineStage.ROOM -> RoomPanel(s.roomCode.orEmpty(), onCancel = onBack)
                OnlineStage.COUNTDOWN -> Column {
                    s.opponent?.let {
                        Text(
                            "${s.me} vs ${it.username} (${it.rating})",
                            Modifier.fillMaxWidth().padding(16.dp), textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.titleMedium,
                        )
                    }
                    Countdown(s.countdown)
                }
                OnlineStage.PLAYING -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    RaceBars(s.me, s.you, s.opponent?.username ?: "Opponent", s.opponentScore)
                    TimerBar(s.timeLeftMs, s.durationMs)
                    if (s.opponentLeft) Text("Your opponent left. Finish the clock to take the win.", color = MaterialTheme.colorScheme.secondary)
                    QuestionCard(s.questionText, s.input, s.feedback, Modifier.weight(1f))
                    NumberPad(onDigit = vm::digit, onBackspace = vm::backspace, onSkip = vm::skip, enabled = !s.waitingForResult)
                }
                OnlineStage.FINISHED -> {
                    val r = s.result!!
                    val opponent = s.opponent?.username ?: "Opponent"
                    ResultSummary(
                        title = when (r.outcome) { "win" -> "You won"; "loss" -> "$opponent won"; else -> "It's a draw" },
                        subtitle = if (r.ranked) "Rating ${r.ratingBefore} → ${r.ratingAfter}" else "Friendly match, rating unchanged",
                        stats = listOf("You" to "${r.you}", opponent to "${r.opponent}"),
                        onPlayAgain = if (mode == "ranked") vm::connect else null,
                        onDone = onBack,
                    )
                }
                OnlineStage.ERROR -> CenteredMessage(s.error ?: "Something went wrong.", action = "Try again" to vm::connect)
            }
        }
    }
}

@Composable
private fun Waiting(text: String, onCancel: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        CircularProgressIndicator()
        Spacer(Modifier.height(24.dp))
        Text(text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onCancel) { Text("Cancel") }
    }
}

@Composable
private fun RoomPanel(code: String, onCancel: () -> Unit) {
    val context = LocalContext.current
    Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Text("Room code", style = MaterialTheme.typography.titleMedium)
        Text(code, fontSize = 44.sp, fontWeight = FontWeight.Bold, letterSpacing = 6.sp)
        Spacer(Modifier.height(12.dp))
        Text("Share the code. The duel starts when your friend joins.", textAlign = TextAlign.Center)
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = {
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Duel me in MathGameQuizz! Room code $code or open mathgamequizz://duel/$code")
                }
                context.startActivity(Intent.createChooser(send, "Share room code"))
            }) { Text("Share") }
            OutlinedButton(onClick = onCancel) { Text("Cancel") }
        }
        Spacer(Modifier.height(24.dp))
        CircularProgressIndicator()
    }
}
