package com.math.game.quizz.game

import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.OpStat
import com.math.game.quizz.data.SessionRecord
import com.math.game.quizz.engine.AdaptiveDifficulty
import com.math.game.quizz.engine.Operation
import com.math.game.quizz.engine.Question
import com.math.game.quizz.engine.QuestionGenerator
import com.math.game.quizz.engine.Scoring
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.UUID

fun interface Clock {
    fun nowMs(): Long

    companion object {
        val System = Clock { java.lang.System.nanoTime() / 1_000_000 }
    }
}

enum class Phase { READY, RUNNING, FINISHED }

/** Shown briefly after an answer; [id] changes each time so the UI can animate repeats. */
data class Feedback(val correct: Boolean, val id: Long, val reveal: Int? = null)

data class SprintConfig(
    val startLevel: Int,
    val operations: Set<Operation> = Operation.entries.toSet(),
    val seed: Long = System.currentTimeMillis(),
    val adaptive: Boolean = true,
    /** null = untimed (Practice). */
    val durationMs: Long? = 60_000,
    /** Practice moves on after a wrong answer and shows the right one; Sprint keeps the question. */
    val moveOnWrong: Boolean = false,
)

data class SprintState(
    val phase: Phase = Phase.READY,
    val question: Question? = null,
    val input: String = "",
    val score: Int = 0,
    val correct: Int = 0,
    val wrong: Int = 0,
    val level: Int = 1,
    val timeLeftMs: Long? = null,
    val durationMs: Long? = null,
    val feedback: Feedback? = null,
    val perOp: Map<Operation, OpStat> = emptyMap(),
    val totalCorrectMs: Long = 0,
) {
    val avgMs: Long get() = if (correct == 0) 0 else totalCorrectMs / correct
}

/**
 * Timed arithmetic run. Typing auto-checks once the input is as long as the answer,
 * so there is no submit button. Used by Sprint, Practice and the Daily Workout.
 */
class SprintGame(
    private val config: SprintConfig,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.System,
) {
    private val generator = QuestionGenerator(config.seed, config.operations)
    private val adaptive = AdaptiveDifficulty(config.startLevel, config.adaptive)
    private val _state = MutableStateFlow(SprintState(level = adaptive.level, durationMs = config.durationMs, timeLeftMs = config.durationMs))
    val state: StateFlow<SprintState> = _state.asStateFlow()

    private var startedAt = 0L
    private var wallStart = 0L
    private var questionShownAt = 0L
    private var feedbackCounter = 0L
    private var timerJob: Job? = null
    var onFinished: ((SessionRecord) -> Unit)? = null
    var onAnswer: ((Boolean) -> Unit)? = null

    fun start() {
        if (_state.value.phase != Phase.READY) return
        startedAt = clock.nowMs()
        wallStart = System.currentTimeMillis()
        _state.update { it.copy(phase = Phase.RUNNING) }
        nextQuestion()
        config.durationMs?.let { duration ->
            timerJob = scope.launch {
                while (isActive) {
                    val left = (duration - (clock.nowMs() - startedAt)).coerceAtLeast(0)
                    _state.update { it.copy(timeLeftMs = left) }
                    if (left == 0L) { finish(); break }
                    delay(50)
                }
            }
        }
    }

    fun digit(d: Int) {
        val s = _state.value
        val q = s.question ?: return
        if (s.phase != Phase.RUNNING || s.input.length >= 7) return
        val input = s.input + d
        _state.update { it.copy(input = input) }
        if (input.length >= q.answerLength) check(input.toInt(), q)
    }

    fun backspace() {
        _state.update { it.copy(input = it.input.dropLast(1)) }
    }

    fun skip() {
        val s = _state.value
        val q = s.question ?: return
        if (s.phase != Phase.RUNNING) return
        registerAnswer(q, correct = false, elapsed = clock.nowMs() - questionShownAt)
        _state.update { it.copy(feedback = Feedback(false, ++feedbackCounter, reveal = q.answer)) }
        nextQuestion()
    }

    private fun check(value: Int, q: Question) {
        val elapsed = clock.nowMs() - questionShownAt
        val correct = value == q.answer
        registerAnswer(q, correct, elapsed)
        onAnswer?.invoke(correct)
        if (correct) {
            _state.update {
                it.copy(
                    score = it.score + Scoring.points(it.level, elapsed),
                    totalCorrectMs = it.totalCorrectMs + elapsed,
                    feedback = Feedback(true, ++feedbackCounter),
                )
            }
            nextQuestion()
        } else if (config.moveOnWrong) {
            _state.update { it.copy(feedback = Feedback(false, ++feedbackCounter, reveal = q.answer)) }
            nextQuestion()
        } else {
            _state.update { it.copy(input = "", feedback = Feedback(false, ++feedbackCounter)) }
        }
    }

    private fun registerAnswer(q: Question, correct: Boolean, elapsed: Long) {
        adaptive.record(correct, elapsed)
        _state.update {
            val stat = it.perOp[q.op] ?: OpStat()
            val add = if (correct) OpStat(1, 0, elapsed) else OpStat(0, 1, 0)
            it.copy(
                correct = it.correct + if (correct) 1 else 0,
                wrong = it.wrong + if (correct) 0 else 1,
                perOp = it.perOp + (q.op to stat + add),
            )
        }
    }

    private fun nextQuestion() {
        val q = generator.next(adaptive.level)
        questionShownAt = clock.nowMs()
        _state.update { it.copy(question = q, input = "", level = adaptive.level) }
    }

    fun finish() {
        if (_state.value.phase == Phase.FINISHED) return
        timerJob?.cancel()
        _state.update { it.copy(phase = Phase.FINISHED, input = "") }
        onFinished?.invoke(toRecord(GameMode.SPRINT))
    }

    fun toRecord(mode: GameMode): SessionRecord {
        val s = _state.value
        return SessionRecord(
            id = UUID.randomUUID().toString(),
            mode = mode,
            startedAt = wallStart,
            durationMs = if (startedAt == 0L) 0 else clock.nowMs() - startedAt,
            correct = s.correct,
            wrong = s.wrong,
            score = s.score,
            level = s.level,
            avgMs = s.avgMs,
            perOp = s.perOp,
        )
    }
}
