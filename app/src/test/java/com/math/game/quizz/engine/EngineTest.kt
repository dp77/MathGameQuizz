package com.math.game.quizz.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class QuestionGeneratorTest {
    @Test
    fun sameSeedGivesSameQuestions() {
        val a = QuestionGenerator(7)
        val b = QuestionGenerator(7)
        repeat(50) { assertEquals(a.next(5), b.next(5)) }
    }

    @Test
    fun answersAreCorrectWholeAndNonNegative() {
        val gen = QuestionGenerator(1)
        for (level in MIN_LEVEL..MAX_LEVEL) repeat(300) {
            val q = gen.next(level)
            assertEquals(q.op.apply(q.left, q.right), q.answer)
            assertTrue(q.answer >= 0)
            if (q.op == Operation.DIVIDE) assertEquals(0, q.left % q.right)
            assertEquals(q.answer.toString().length, q.answerLength)
        }
    }

    @Test
    fun respectsChosenOperations() {
        val gen = QuestionGenerator(3, setOf(Operation.MULTIPLY))
        repeat(100) { assertEquals(Operation.MULTIPLY, gen.next(4).op) }
    }

    @Test
    fun levelOneStaysSmall() {
        val gen = QuestionGenerator(9, setOf(Operation.ADD))
        repeat(200) { val q = gen.next(1); assertTrue(q.left <= 9 && q.right <= 9) }
    }
}

class AdaptiveAndRatingTest {
    @Test
    fun levelRisesAfterQuickStreakAndFallsAfterMisses() {
        val a = AdaptiveDifficulty(3)
        repeat(3) { a.record(correct = true, elapsedMs = 500) }
        assertEquals(4, a.level)
        a.record(false, 500); a.record(false, 500)
        assertEquals(3, a.level)
    }

    @Test
    fun disabledAdaptiveNeverMoves() {
        val a = AdaptiveDifficulty(3, enabled = false)
        repeat(10) { a.record(true, 100) }
        assertEquals(3, a.level)
    }

    @Test
    fun eloIsZeroSumForEqualRatings() {
        val win = Elo.update(1000, 1000, 1.0)
        val loss = Elo.update(1000, 1000, 0.0)
        assertEquals(1016, win)
        assertEquals(984, loss)
        assertEquals(1000, Elo.update(1000, 1000, 0.5))
    }

    @Test
    fun scoringRewardsSpeed() {
        assertTrue(Scoring.points(1, 500) > Scoring.points(1, 2_900))
        assertEquals(10, Scoring.points(1, 10_000))
    }
}

class GridPuzzleTest {
    @Test
    fun generatedPuzzlesHaveOneSolutionAndTheTrueValuesSolveThem() {
        for (difficulty in GridDifficulty.entries) for (seed in 0L until 30L) {
            val p = GridPuzzleGenerator.generate(difficulty, seed)
            assertTrue(p.check(p.values).solved)
            assertEquals(1, GridPuzzleGenerator.countSolutions(p))
            assertTrue(p.hidden.isNotEmpty())
        }
    }

    @Test
    fun sameSeedSamePuzzle() {
        assertEquals(
            GridPuzzleGenerator.generate(GridDifficulty.MEDIUM, 11),
            GridPuzzleGenerator.generate(GridDifficulty.MEDIUM, 11),
        )
    }

    @Test
    fun wrongFillIsReported() {
        val p = GridPuzzleGenerator.generate(GridDifficulty.EASY, 5)
        val cell = p.hidden.first()
        val cells = p.values.toMutableList().also { it[cell] = it[cell] + 1 }
        assertFalse(p.check(cells).solved)
    }
}

class StreakTest {
    @Test
    fun consecutiveDaysGrowTheStreak() {
        var s = StreakState()
        s = StreakLogic.onWorkoutCompleted(s, 100)
        s = StreakLogic.onWorkoutCompleted(s, 101)
        s = StreakLogic.onWorkoutCompleted(s, 101)
        assertEquals(2, s.current)
        assertEquals(2, s.best)
    }

    @Test
    fun aMissedDayResetsWithoutFreezes() {
        var s = StreakLogic.onWorkoutCompleted(StreakState(), 100)
        s = StreakLogic.onWorkoutCompleted(s, 102)
        assertEquals(1, s.current)
        assertEquals(0, StreakLogic.displayed(StreakLogic.onWorkoutCompleted(StreakState(), 100), 102))
    }

    @Test
    fun sevenDaysEarnAFreezeThatCoversAMissedDay() {
        var s = StreakState()
        for (d in 0L until 7L) s = StreakLogic.onWorkoutCompleted(s, d)
        assertEquals(1, s.freezes)
        assertEquals(7, StreakLogic.displayed(s, 8))
        s = StreakLogic.onWorkoutCompleted(s, 8)
        assertEquals(8, s.current)
        assertEquals(0, s.freezes)
    }

    @Test
    fun dailySeedDiffersByDayAndRound() {
        assertNotEquals(DailySeed.forDay(1), DailySeed.forDay(2))
        assertNotEquals(DailySeed.forDay(1, 0), DailySeed.forDay(1, 1))
    }
}

class RecallAndBotTest {
    @Test
    fun recallAnswerIsTheSum() {
        val r = RecallGenerator.round(5, Random(1))
        assertEquals(r.numbers.sum(), r.answer)
        assertEquals(3 + 5 / 2, r.numbers.size)
    }

    @Test
    fun strongerBotsAreFasterAndMoreAccurate() {
        val weak = BotOpponent(800, 1)
        val strong = BotOpponent(1600, 1)
        assertTrue(strong.meanMs < weak.meanMs)
        assertTrue(strong.accuracy > weak.accuracy)
    }
}
