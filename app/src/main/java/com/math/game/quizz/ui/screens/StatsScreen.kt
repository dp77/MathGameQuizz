package com.math.game.quizz.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.OpStat
import com.math.game.quizz.data.SessionRecord
import com.math.game.quizz.engine.Operation
import com.math.game.quizz.ui.appContainer
import com.math.game.quizz.ui.components.CenteredMessage
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.SectionTitle
import com.math.game.quizz.ui.components.StatTile
import com.math.game.quizz.ui.components.formatMs
import com.math.game.quizz.ui.components.formatPercent
import java.text.DateFormat
import java.util.Date

@Composable
fun StatsScreen(onBack: () -> Unit) {
    val container = appContainer()
    val sessions by container.sessions.sessions.collectAsStateWithLifecycle()

    ScreenScaffold("Stats", onBack) { padding ->
        if (sessions.isEmpty()) {
            CenteredMessage("Play a game and your progress will show up here.", Modifier.padding(padding))
            return@ScreenScaffold
        }
        val sprints = remember(sessions) { sessions.filter { it.mode == GameMode.SPRINT }.take(30).reversed() }
        val perOp = remember(sessions) {
            sessions.flatMap { it.perOp.entries }.groupBy({ it.key }, { it.value }).mapValues { (_, v) -> v.fold(OpStat()) { a, b -> a + b } }
        }
        val totalCorrect = sessions.sumOf { it.correct }
        val totalAnswered = sessions.sumOf { it.correct + it.wrong }
        val duels = sessions.filter { it.mode == GameMode.BOT_DUEL || it.mode == GameMode.ONLINE_DUEL }

        LazyColumn(Modifier.fillMaxSize().padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatTile("Games", "${sessions.size}", Modifier.weight(1f))
                    StatTile("Answered", "$totalAnswered", Modifier.weight(1f))
                    StatTile("Accuracy", formatPercent(if (totalAnswered == 0) 0.0 else totalCorrect.toDouble() / totalAnswered), Modifier.weight(1f))
                }
            }
            if (duels.isNotEmpty()) item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    StatTile("Duels won", "${duels.count { it.outcome == "win" }}", Modifier.weight(1f))
                    StatTile("Lost", "${duels.count { it.outcome == "loss" }}", Modifier.weight(1f))
                    StatTile("Drawn", "${duels.count { it.outcome == "draw" }}", Modifier.weight(1f))
                }
            }
            if (sprints.size >= 2) item {
                SectionTitle("Sprint scores (last ${sprints.size})")
                ScoreChart(sprints.map { it.score })
            }
            item { SectionTitle("By operation") }
            items(Operation.entries) { op ->
                val stat = perOp[op] ?: OpStat()
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Text(op.label, Modifier.width(120.dp))
                    LinearProgressIndicator(
                        progress = { stat.accuracy.toFloat() },
                        modifier = Modifier.weight(1f).height(10.dp).clip(RoundedCornerShape(5.dp)),
                    )
                    Text(
                        if (stat.answered == 0) "–" else "${formatPercent(stat.accuracy)} · ${formatMs(stat.avgMs)}",
                        Modifier.width(110.dp).padding(start = 8.dp),
                        style = MaterialTheme.typography.labelMedium,
                    )
                }
            }
            item { SectionTitle("Recent games") }
            items(sessions.take(25), key = { it.id }) { RecentRow(it) }
        }
    }
}

@Composable
private fun ScoreChart(values: List<Int>) {
    val line = MaterialTheme.colorScheme.primary
    val grid = MaterialTheme.colorScheme.outlineVariant
    val max = (values.maxOrNull() ?: 1).coerceAtLeast(1)
    Column {
        Canvas(Modifier.fillMaxWidth().height(160.dp)) {
            val stepX = size.width / (values.size - 1).coerceAtLeast(1)
            for (i in 0..4) {
                val y = size.height * i / 4f
                drawLine(grid, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            val path = Path()
            values.forEachIndexed { i, v ->
                val point = Offset(i * stepX, size.height - (v.toFloat() / max) * size.height)
                if (i == 0) path.moveTo(point.x, point.y) else path.lineTo(point.x, point.y)
                drawCircle(line, radius = 4.dp.toPx(), center = point)
            }
            drawPath(path, line, style = Stroke(width = 3.dp.toPx()))
        }
        Text("Best $max", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun RecentRow(r: SessionRecord) {
    val date = remember(r.startedAt) { DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(r.startedAt)) }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.mode.label + (r.outcome?.let { " · $it" } ?: ""), style = MaterialTheme.typography.bodyLarge)
            Text(date, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("${r.score}", style = MaterialTheme.typography.titleMedium)
    }
}
