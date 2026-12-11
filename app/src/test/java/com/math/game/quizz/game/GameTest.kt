package com.math.game.quizz.game

import com.math.game.quizz.engine.GridDifficulty
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class GameTest {
    private fun TestScope.clock() = Clock { testScheduler.currentTime }

    private fun SprintGame.type(value: Int) = value.toString().forEach { digit(it.digitToInt()) }

    @Test
    fun sprintCountsAnswersAndEndsOnTime() = runTest {
        val game = SprintGame(SprintConfig(startLevel = 2, seed = 1, adaptive = false), backgroundScope, clock())
        var finished = false
        game.onFinished = { finished = true }
        game.start()
        repeat(5) { game.type(game.state.value.question!!.answer) }
        val q = game.state.value.question!!
        game.type(if (q.answer == 0) 1 else q.answer - 1 + if (q.answerLength != (q.answer - 1).toString().length) 2 else 0)
        assertEquals(5, game.state.value.correct)
        assertEquals(1, game.state.value.wrong)
        assertEquals(q, game.state.value.question) // stays on the question after a miss
        advanceTimeBy(61_000); runCurrent()
        assertTrue(finished)
        assertEquals(Phase.FINISHED, game.state.value.phase)
    }

    @Test
    fun practiceMovesOnAfterAMissAndShowsTheAnswer() = runTest {
        val game = SprintGame(
            SprintConfig(startLevel = 1, seed = 3, adaptive = false, durationMs = null, moveOnWrong = true),
            backgroundScope, clock(),
        )
        game.start()
        val q = game.state.value.question!!
        game.skip()
        assertEquals(q.answer, game.state.value.feedback?.reveal)
        assertEquals(null, game.state.value.timeLeftMs)
    }

    @Test
    fun gridSolvesWhenTheRightNumbersArePlaced() = runTest {
        val game = GridGame(GridDifficulty.EASY, 4, backgroundScope, clock())
        var done = false
        game.onFinished = { done = true }
        val p = game.state.value.puzzle
        val tray = p.tray.toMutableList()
        val used = mutableSetOf<Int>()
        for (cell in p.hidden.sorted()) {
            game.select(cell)
            val idx = tray.indices.first { it !in used && tray[it] == p.values[cell] }
            used += idx
            game.place(idx)
        }
        assertTrue(game.state.value.solved)
        assertTrue(done)
    }

    @Test
    fun botDuelProducesAnOutcome() = runTest {
        val duel = BotDuelGame(1000, 9, backgroundScope, clock())
        var after: Int? = null
        duel.onFinished = { _, rating -> after = rating }
        duel.start()
        advanceTimeBy(3_500); runCurrent()
        repeat(10) { duel.sprint.type(duel.sprint.state.value.question!!.answer) }
        advanceTimeBy(61_000); runCurrent()
        assertNotNull(after)
        assertNotNull(duel.state.value.outcome)
    }
}
