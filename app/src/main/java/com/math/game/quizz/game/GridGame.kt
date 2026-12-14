package com.math.game.quizz.game

import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.SessionRecord
import com.math.game.quizz.engine.GridDifficulty
import com.math.game.quizz.engine.GridPuzzle
import com.math.game.quizz.engine.GridPuzzleGenerator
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

data class GridState(
    val puzzle: GridPuzzle,
    /** Value placed in each hidden cell, by cell index; visible cells are not in the map. */
    val placed: Map<Int, Int> = emptyMap(),
    /** Which tray slot each placed cell came from. */
    val trayUsedBy: Map<Int, Int> = emptyMap(),
    val selected: Int? = null,
    val badRows: Set<Int> = emptySet(),
    val badCols: Set<Int> = emptySet(),
    val mistakes: Int = 0,
    val elapsedMs: Long = 0,
    val solved: Boolean = false,
    val score: Int = 0,
) {
    val tray: List<Int> get() = puzzle.tray
    fun cellValue(i: Int): Int? = if (i in puzzle.hidden) placed[i] else puzzle.values[i]
    val full: Boolean get() = puzzle.hidden.all { it in placed }
}

/** Fill the blank cells from the tray so every row and column works out. */
class GridGame(
    difficulty: GridDifficulty,
    seed: Long,
    private val scope: CoroutineScope,
    private val clock: Clock = Clock.System,
) {
    private val puzzle = GridPuzzleGenerator.generate(difficulty, seed)
    private val _state = MutableStateFlow(GridState(puzzle, selected = puzzle.hidden.minOrNull()))
    val state: StateFlow<GridState> = _state.asStateFlow()
    private val startedAt = clock.nowMs()
    private val wallStart = System.currentTimeMillis()
    private var timer: Job? = null
    var onFinished: ((SessionRecord) -> Unit)? = null
    var onAnswer: ((Boolean) -> Unit)? = null

    fun start() {
        if (timer != null) return
        timer = scope.launch {
            while (isActive && !_state.value.solved) {
                _state.update { it.copy(elapsedMs = clock.nowMs() - startedAt) }
                delay(250)
            }
        }
    }

    fun select(cell: Int) {
        if (cell !in puzzle.hidden || _state.value.solved) return
        _state.update { it.copy(selected = cell) }
    }

    fun place(trayIndex: Int) {
        val s = _state.value
        val cell = s.selected ?: return
        if (s.solved || trayIndex in s.trayUsedBy.values) return
        _state.update {
            it.copy(
                placed = it.placed + (cell to it.tray[trayIndex]),
                trayUsedBy = it.trayUsedBy + (cell to trayIndex),
                badRows = emptySet(), badCols = emptySet(),
                selected = puzzle.hidden.sorted().firstOrNull { c -> c != cell && c !in it.placed } ?: cell,
            )
        }
        if (_state.value.full) check()
    }

    fun clear(cell: Int) {
        if (_state.value.solved) return
        _state.update { it.copy(placed = it.placed - cell, trayUsedBy = it.trayUsedBy - cell, selected = cell) }
    }

    private fun check() {
        val s = _state.value
        val cells = (0 until 9).map { s.cellValue(it) ?: 0 }
        val result = puzzle.check(cells)
        onAnswer?.invoke(result.solved)
        if (result.solved) {
            timer?.cancel()
            val seconds = ((clock.nowMs() - startedAt) / 1000).toInt()
            val score = (puzzle.hidden.size * 60 - seconds - s.mistakes * 15).coerceAtLeast(10)
            _state.update { it.copy(solved = true, score = score, elapsedMs = clock.nowMs() - startedAt) }
            onFinished?.invoke(toRecord())
        } else {
            _state.update { it.copy(badRows = result.rows, badCols = result.cols, mistakes = it.mistakes + 1) }
        }
    }

    fun stop() { timer?.cancel() }

    fun toRecord(mode: GameMode = GameMode.GRID): SessionRecord {
        val s = _state.value
        return SessionRecord(
            id = UUID.randomUUID().toString(), mode = mode, startedAt = wallStart,
            durationMs = s.elapsedMs, correct = if (s.solved) 1 else 0, wrong = s.mistakes,
            score = s.score, level = puzzle.hidden.size, avgMs = 0,
        )
    }
}
