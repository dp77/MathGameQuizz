package com.math.game.quizz.game

import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.SessionRecord
import com.math.game.quizz.engine.RecallGenerator
import com.math.game.quizz.engine.RecallRound
import com.math.game.quizz.engine.clampLevel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.random.Random

enum class RecallPhase { READY, SHOWING, ANSWERING, REVEAL, FINISHED }

data class RecallState(
    val phase: RecallPhase = RecallPhase.READY,
    val round: Int = 0,
    val rounds: Int = 5,
    val level: Int = 1,
    /** Number currently on screen while SHOWING; null in the short gap between numbers. */
    val shown: Int? = null,
    val shownIndex: Int = 0,
    val count: Int = 0,
    val input: String = "",
    val lastCorrect: Boolean? = null,
    val lastAnswer: Int? = null,
    val correct: Int = 0,
    val score: Int = 0,
)

/** Numbers flash one at a time; the player types the total. Level goes up after a right answer. */
class RecallGame(
    startLevel: Int,
    seed: Long,
    private val scope: CoroutineScope,
    private val rounds: Int = 5,
    private val adaptive: Boolean = true,
) {
    private val random = Random(seed)
    private var current: RecallRound? = null
    private var startedWall = 0L
    private val _state = MutableStateFlow(RecallState(level = startLevel.clampLevel(), rounds = rounds))
    val state: StateFlow<RecallState> = _state.asStateFlow()
    var onFinished: ((SessionRecord) -> Unit)? = null
    var onAnswer: ((Boolean) -> Unit)? = null

    fun start() {
        if (_state.value.phase != RecallPhase.READY) return
        startedWall = System.currentTimeMillis()
        playRound()
    }

    private fun playRound() {
        val s = _state.value
        val round = RecallGenerator.round(s.level, random)
        current = round
        _state.update { it.copy(phase = RecallPhase.SHOWING, round = it.round + 1, input = "", count = round.numbers.size) }
        scope.launch {
            delay(600)
            round.numbers.forEachIndexed { i, n ->
                _state.update { it.copy(shown = n, shownIndex = i) }
                delay(round.showMs)
                _state.update { it.copy(shown = null) }
                delay(150)
            }
            _state.update { it.copy(phase = RecallPhase.ANSWERING) }
        }
    }

    fun digit(d: Int) {
        if (_state.value.phase != RecallPhase.ANSWERING) return
        _state.update { if (it.input.length < 6) it.copy(input = it.input + d) else it }
    }

    fun backspace() = _state.update { it.copy(input = it.input.dropLast(1)) }

    fun submit() {
        val s = _state.value
        val round = current ?: return
        if (s.phase != RecallPhase.ANSWERING || s.input.isEmpty()) return
        val ok = s.input.toInt() == round.answer
        onAnswer?.invoke(ok)
        _state.update {
            it.copy(
                phase = RecallPhase.REVEAL,
                lastCorrect = ok,
                lastAnswer = round.answer,
                correct = it.correct + if (ok) 1 else 0,
                score = it.score + if (ok) 20 + it.level * 5 else 0,
                level = if (!adaptive) it.level else if (ok) (it.level + 1).clampLevel() else (it.level - 1).clampLevel(),
            )
        }
    }

    fun next() {
        val s = _state.value
        if (s.phase != RecallPhase.REVEAL) return
        if (s.round >= rounds) {
            _state.update { it.copy(phase = RecallPhase.FINISHED) }
            onFinished?.invoke(toRecord())
        } else {
            playRound()
        }
    }

    fun toRecord(mode: GameMode = GameMode.RECALL): SessionRecord {
        val s = _state.value
        return SessionRecord(
            id = UUID.randomUUID().toString(), mode = mode, startedAt = startedWall,
            durationMs = System.currentTimeMillis() - startedWall,
            correct = s.correct, wrong = s.round - s.correct, score = s.score, level = s.level, avgMs = 0,
        )
    }
}
