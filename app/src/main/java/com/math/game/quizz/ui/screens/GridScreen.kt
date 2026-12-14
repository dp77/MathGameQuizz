@file:OptIn(ExperimentalLayoutApi::class)

package com.math.game.quizz.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.engine.GridDifficulty
import com.math.game.quizz.game.GridGame
import com.math.game.quizz.game.GridState
import com.math.game.quizz.ui.components.ResultSummary
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.StatTile
import com.math.game.quizz.ui.components.formatMs
import com.math.game.quizz.ui.containerViewModel
import com.math.game.quizz.ui.rememberAnswerFeedback
import com.math.game.quizz.ui.theme.Wrong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class GridViewModel(private val c: AppContainer, private val difficulty: GridDifficulty) : ViewModel() {
    private val _game = MutableStateFlow(newGame())
    val game: StateFlow<GridGame> = _game.asStateFlow()

    private fun newGame() = GridGame(difficulty, System.nanoTime(), viewModelScope).also { g ->
        g.onFinished = { record -> c.recordSession(record) }
        g.start()
    }

    fun restart() {
        _game.value.stop()
        _game.value = newGame()
    }
}

@Composable
fun GridScreen(difficulty: String, onBack: () -> Unit) {
    val diff = GridDifficulty.entries.firstOrNull { it.name == difficulty } ?: GridDifficulty.MEDIUM
    val vm = containerViewModel(key = "grid-$difficulty") { GridViewModel(it, diff) }
    val game by vm.game.collectAsStateWithLifecycle()
    val state by game.state.collectAsStateWithLifecycle()
    val feedback = rememberAnswerFeedback()
    game.onAnswer = feedback

    ScreenScaffold("Grid Puzzle · ${diff.label}", onBack) { padding ->
        if (state.solved) {
            ResultSummary(
                title = "Solved",
                stats = listOf(
                    "Score" to "${state.score}",
                    "Time" to formatMs(state.elapsedMs),
                    "Blanks" to "${state.puzzle.hidden.size}",
                    "Wrong checks" to "${state.mistakes}",
                ),
                onPlayAgain = vm::restart,
                onDone = onBack,
                modifier = Modifier.padding(padding),
            )
        } else {
            GridPlay(state, game::select, game::place, game::clear, Modifier.padding(padding))
        }
    }
}

@Composable
fun GridPlay(
    state: GridState,
    onSelect: (Int) -> Unit,
    onPlace: (Int) -> Unit,
    onClear: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatTile("Time", formatMs(state.elapsedMs), Modifier.weight(1f))
            StatTile("Wrong checks", "${state.mistakes}", Modifier.weight(1f))
        }
        Text(
            "Rows and columns are worked left to right and top to bottom, ignoring the usual order of operations. Tap a blank, then a number. Tap a filled blank to clear it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // 7×7 layout: numbers at even positions, operators between, "=" and results on the last two lines.
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            for (gr in 0 until 7) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    for (gc in 0 until 7) {
                        Box(Modifier.weight(1f).aspectRatio(1f), contentAlignment = Alignment.Center) {
                            GridSlot(gr, gc, state, onSelect, onClear)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            state.tray.forEachIndexed { i, value ->
                val used = i in state.trayUsedBy.values
                FilledTonalButton(onClick = { onPlace(i) }, enabled = !used, modifier = Modifier.size(64.dp)) {
                    Text("$value", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun GridSlot(gr: Int, gc: Int, state: GridState, onSelect: (Int) -> Unit, onClear: (Int) -> Unit) {
    val p = state.puzzle
    when {
        gr % 2 == 0 && gc % 2 == 0 && gr < 6 && gc < 6 -> {
            val cell = (gr / 2) * 3 + gc / 2
            val hidden = cell in p.hidden
            val value = state.cellValue(cell)
            val selected = state.selected == cell
            val bad = (gr / 2) in state.badRows || (gc / 2) in state.badCols
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = when {
                    !hidden -> MaterialTheme.colorScheme.surfaceVariant
                    selected -> MaterialTheme.colorScheme.primaryContainer
                    else -> MaterialTheme.colorScheme.surface
                },
                border = if (hidden) BorderStroke(2.dp, if (bad) Wrong else MaterialTheme.colorScheme.primary) else null,
                modifier = Modifier.fillMaxSize().clickable(enabled = hidden) {
                    if (value != null) onClear(cell) else onSelect(cell)
                },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(value?.toString() ?: "", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        // Row operator between two numbers.
        gr % 2 == 0 && gr < 6 && gc % 2 == 1 && gc < 5 -> OpText(p.rowOp(gr / 2, gc / 2).symbol)
        // Row "=" and result.
        gr % 2 == 0 && gr < 6 && gc == 5 -> OpText("=")
        gr % 2 == 0 && gr < 6 && gc == 6 -> ResultText(p.rowResults[gr / 2], (gr / 2) in state.badRows)
        // Column operator between two numbers.
        gr % 2 == 1 && gr < 5 && gc % 2 == 0 && gc < 6 -> OpText(p.colOp(gc / 2, gr / 2).symbol)
        gr == 5 && gc % 2 == 0 && gc < 6 -> OpText("=")
        gr == 6 && gc % 2 == 0 && gc < 6 -> ResultText(p.colResults[gc / 2], (gc / 2) in state.badCols)
        else -> Unit
    }
}

@Composable
private fun OpText(s: String) {
    Text(s, fontSize = 20.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun ResultText(value: Int, bad: Boolean) {
    Text(
        "$value",
        fontSize = 18.sp,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
        color = if (bad) Wrong else MaterialTheme.colorScheme.secondary,
    )
}
