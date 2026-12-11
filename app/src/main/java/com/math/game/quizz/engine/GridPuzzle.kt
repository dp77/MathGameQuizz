package com.math.game.quizz.engine

import kotlin.random.Random

/**
 * A 3×3 cross-number puzzle. Each row and each column is an equation read left to right
 * (or top to bottom) with no operator precedence: ((a op b) op c) = result.
 * Cells are indexed 0..8, row by row. Hidden cells must be filled from the tray.
 */
data class GridPuzzle(
    val values: List<Int>,
    /** Operators inside each row: index row * 2 + k. */
    val rowOps: List<Operation>,
    /** Operators inside each column: index k * 3 + column. */
    val colOps: List<Operation>,
    val rowResults: List<Int>,
    val colResults: List<Int>,
    val hidden: Set<Int>,
) {
    val tray: List<Int> get() = hidden.map { values[it] }.sorted()

    fun rowOp(row: Int, k: Int) = rowOps[row * 2 + k]
    fun colOp(col: Int, k: Int) = colOps[k * 3 + col]

    /** Returns the rows and columns whose equations fail with the given cell values. */
    fun check(cells: List<Int>): Mistakes {
        val badRows = (0 until 3).filter { r -> evalRow(cells, r) != rowResults[r] }.toSet()
        val badCols = (0 until 3).filter { c -> evalCol(cells, c) != colResults[c] }.toSet()
        return Mistakes(badRows, badCols)
    }

    data class Mistakes(val rows: Set<Int>, val cols: Set<Int>) {
        val solved get() = rows.isEmpty() && cols.isEmpty()
    }

    fun evalRow(cells: List<Int>, r: Int): Int {
        val a = cells[r * 3]; val b = cells[r * 3 + 1]; val c = cells[r * 3 + 2]
        return rowOp(r, 1).apply(rowOp(r, 0).apply(a, b), c)
    }

    fun evalCol(cells: List<Int>, c: Int): Int {
        val a = cells[c]; val b = cells[3 + c]; val d = cells[6 + c]
        return colOp(c, 1).apply(colOp(c, 0).apply(a, b), d)
    }
}

enum class GridDifficulty(val label: String, val blanks: Int, val maxValue: Int) {
    EASY("Easy", 3, 9),
    MEDIUM("Medium", 5, 12),
    HARD("Hard", 7, 20),
}

object GridPuzzleGenerator {
    private val ops = listOf(Operation.ADD, Operation.SUBTRACT, Operation.MULTIPLY)

    fun generate(difficulty: GridDifficulty, seed: Long): GridPuzzle {
        val random = Random(seed)
        var best: GridPuzzle? = null
        repeat(40) {
            val candidate = attempt(difficulty, random)
            if (best == null || candidate.hidden.size > best!!.hidden.size) best = candidate
            if (candidate.hidden.size >= difficulty.blanks) return candidate
        }
        return best!!
    }

    private fun attempt(difficulty: GridDifficulty, random: Random): GridPuzzle {
        val values = List(9) { random.nextInt(1, difficulty.maxValue + 1) }
        // Keep multiplication rare so results stay readable.
        fun pickOp() = if (random.nextInt(4) == 0) Operation.MULTIPLY else ops[random.nextInt(2)]
        val rowOps = List(6) { pickOp() }
        val colOps = List(6) { pickOp() }
        val shell = GridPuzzle(values, rowOps, colOps, List(3) { 0 }, List(3) { 0 }, emptySet())
        val rowResults = (0 until 3).map { shell.evalRow(values, it) }
        val colResults = (0 until 3).map { shell.evalCol(values, it) }
        val hidden = (0 until 9).shuffled(random).take(difficulty.blanks).toMutableSet()
        var puzzle = shell.copy(rowResults = rowResults, colResults = colResults, hidden = hidden.toSet())
        // Reveal cells until only one way to place the tray numbers remains.
        val revealOrder = hidden.shuffled(random).toMutableList()
        while (countSolutions(puzzle, limit = 2) > 1 && revealOrder.isNotEmpty()) {
            hidden.remove(revealOrder.removeAt(0))
            puzzle = puzzle.copy(hidden = hidden.toSet())
        }
        return puzzle
    }

    /** Counts distinct ways to place the tray numbers into the hidden cells (stops at [limit]). */
    fun countSolutions(puzzle: GridPuzzle, limit: Int = 2): Int {
        val slots = puzzle.hidden.sorted()
        if (slots.isEmpty()) return 1
        val tray = puzzle.tray
        val used = BooleanArray(tray.size)
        val cells = puzzle.values.toMutableList()
        var count = 0
        fun place(i: Int) {
            if (count >= limit) return
            if (i == slots.size) {
                if (puzzle.check(cells).solved) count++
                return
            }
            var previous: Int? = null
            for (t in tray.indices) {
                if (used[t] || tray[t] == previous) continue // skip duplicate values
                previous = tray[t]
                used[t] = true
                cells[slots[i]] = tray[t]
                place(i + 1)
                used[t] = false
            }
        }
        place(0)
        return count
    }
}
