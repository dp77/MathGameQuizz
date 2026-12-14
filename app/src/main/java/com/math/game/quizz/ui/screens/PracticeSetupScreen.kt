package com.math.game.quizz.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.OpStat
import com.math.game.quizz.data.Settings
import com.math.game.quizz.engine.Operation
import com.math.game.quizz.ui.appContainer
import com.math.game.quizz.ui.components.LevelPicker
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.SectionTitle
import com.math.game.quizz.ui.components.formatPercent

@Composable
fun PracticeSetupScreen(onStart: (level: Int, ops: String) -> Unit, onBack: () -> Unit) {
    val container = appContainer()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = Settings())
    val sessions by container.sessions.sessions.collectAsStateWithLifecycle()
    var level by remember(settings.preferredLevel) { mutableIntStateOf(settings.preferredLevel) }
    var chosen by remember { mutableStateOf(Operation.entries.toSet()) }
    val perOp = remember(sessions) {
        sessions.filter { it.mode == GameMode.SPRINT || it.mode == GameMode.PRACTICE }
            .flatMap { it.perOp.entries }
            .groupBy({ it.key }, { it.value })
            .mapValues { (_, v) -> v.fold(OpStat()) { a, b -> a + b } }
    }
    val weakest = perOp.filter { it.value.answered >= 10 }.minByOrNull { it.value.accuracy }?.key

    ScreenScaffold("Practice", onBack) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("Operations")
            Operation.entries.forEach { op ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Checkbox(
                        checked = op in chosen,
                        onCheckedChange = { on -> chosen = if (on) chosen + op else (chosen - op).ifEmpty { chosen } },
                    )
                    Text("${op.label} (${op.symbol})", Modifier.weight(1f))
                    perOp[op]?.takeIf { it.answered > 0 }?.let {
                        Text(formatPercent(it.accuracy), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
            if (weakest != null) {
                Text(
                    "Your lowest accuracy is ${weakest.label.lowercase()}. Practising it alone is a quick win.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }
            SectionTitle("Difficulty")
            LevelPicker(level, { level = it }, Modifier.fillMaxWidth())
            Spacer(Modifier.weight(1f))
            Button(
                onClick = { onStart(level, chosen.joinToString(",") { it.name }) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Start practice") }
        }
    }
}
