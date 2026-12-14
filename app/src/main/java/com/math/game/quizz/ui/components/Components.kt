@file:OptIn(ExperimentalMaterial3Api::class)

package com.math.game.quizz.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.math.game.quizz.R
import com.math.game.quizz.engine.MAX_LEVEL
import com.math.game.quizz.engine.MIN_LEVEL
import com.math.game.quizz.game.Feedback
import com.math.game.quizz.ui.theme.Correct
import com.math.game.quizz.ui.theme.Wrong

@Composable
fun ScreenScaffold(
    title: String,
    onBack: (() -> Unit)?,
    actions: @Composable RowScope.() -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    if (onBack != null) {
                        IconButton(onClick = onBack) {
                            Icon(painterResource(R.drawable.ic_back), contentDescription = "Back")
                        }
                    }
                },
                actions = actions,
            )
        },
        content = content,
    )
}

/** Calculator-style keypad. [onEnter] is shown only for modes that need an explicit submit. */
@Composable
fun NumberPad(
    onDigit: (Int) -> Unit,
    onBackspace: () -> Unit,
    modifier: Modifier = Modifier,
    onEnter: (() -> Unit)? = null,
    onSkip: (() -> Unit)? = null,
    enabled: Boolean = true,
) {
    val rows = listOf(listOf(7, 8, 9), listOf(4, 5, 6), listOf(1, 2, 3))
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { d -> PadKey(d.toString(), enabled) { onDigit(d) } }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (onSkip != null) PadKey("Skip", enabled, small = true, onClick = onSkip)
            else if (onEnter != null) PadKey("Clear", enabled, small = true) { repeat(8) { onBackspace() } }
            else Spacer(Modifier.weight(1f))
            PadKey("0", enabled) { onDigit(0) }
            PadKey("", enabled, icon = true, onClick = onBackspace)
        }
        if (onEnter != null) {
            Button(onClick = onEnter, enabled = enabled, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                Text("Enter", fontSize = 20.sp)
            }
        }
    }
}

@Composable
private fun RowScope.PadKey(
    label: String,
    enabled: Boolean,
    small: Boolean = false,
    icon: Boolean = false,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(16.dp),
        contentPadding = PaddingValues(0.dp),
        modifier = Modifier.weight(1f).height(64.dp),
    ) {
        if (icon) Icon(painterResource(R.drawable.ic_backspace), contentDescription = "Delete")
        else Text(label, fontSize = if (small) 16.sp else 28.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** The current question and what has been typed, with a colour flash and shake on each answer. */
@Composable
fun QuestionCard(text: String, input: String, feedback: Feedback?, modifier: Modifier = Modifier, hint: String? = null) {
    val shake = remember { Animatable(0f) }
    val flash = remember { Animatable(0f) }
    LaunchedEffect(feedback?.id) {
        if (feedback == null) return@LaunchedEffect
        flash.snapTo(1f)
        if (!feedback.correct) {
            for (x in listOf(18f, -14f, 10f, -6f, 0f)) shake.animateTo(x, tween(45))
        }
        flash.animateTo(0f, tween(400))
    }
    val flashColor = if (feedback?.correct == true) Correct else Wrong
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = modifier.fillMaxWidth().graphicsLayer { translationX = shake.value },
    ) {
        Box(Modifier.background(flashColor.copy(alpha = 0.25f * flash.value)).padding(vertical = 28.dp, horizontal = 16.dp)) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(text, fontSize = 40.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Text(
                    input.ifEmpty { "?" },
                    fontSize = 36.sp,
                    color = if (input.isEmpty()) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold,
                )
                if (hint != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(hint, style = MaterialTheme.typography.bodyMedium, color = Wrong)
                }
            }
        }
    }
}

@Composable
fun TimerBar(timeLeftMs: Long, durationMs: Long, modifier: Modifier = Modifier) {
    val fraction = (timeLeftMs.toFloat() / durationMs).coerceIn(0f, 1f)
    val color by animateColorAsState(if (timeLeftMs < 10_000) Wrong else MaterialTheme.colorScheme.primary, label = "timer")
    Column(modifier.fillMaxWidth()) {
        LinearProgressIndicator(
            progress = { fraction },
            color = color,
            modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp)),
        )
        Text(
            "${(timeLeftMs + 999) / 1000}s",
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.align(Alignment.End).padding(top = 4.dp),
        )
    }
}

@Composable
fun StatTile(label: String, value: String, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier) {
        Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun ResultSummary(
    title: String,
    stats: List<Pair<String, String>>,
    onPlayAgain: (() -> Unit)?,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    extra: @Composable ColumnScope.() -> Unit = {},
) {
    Column(
        modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (subtitle != null) {
            Spacer(Modifier.height(8.dp))
            Text(subtitle, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.secondary, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(24.dp))
        stats.chunked(2).forEach { pair ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                pair.forEach { (label, value) -> StatTile(label, value, Modifier.weight(1f)) }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
        extra()
        Spacer(Modifier.height(24.dp))
        if (onPlayAgain != null) {
            Button(onClick = onPlayAgain, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Play again") }
            Spacer(Modifier.height(8.dp))
        }
        OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Done") }
    }
}

@Composable
fun ModeCard(
    title: String,
    description: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    badge: String? = null,
    highlighted: Boolean = false,
) {
    Card(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = if (highlighted) CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
        else CardDefaults.cardColors(),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(description, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (badge != null) {
                Spacer(Modifier.width(8.dp))
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
                    Text(badge, Modifier.padding(horizontal = 10.dp, vertical = 4.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = modifier.padding(top = 20.dp, bottom = 8.dp),
    )
}

@Composable
fun LevelPicker(level: Int, onLevel: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text("Level", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
        OutlinedButton(onClick = { onLevel((level - 1).coerceAtLeast(MIN_LEVEL)) }, enabled = level > MIN_LEVEL) { Text("−") }
        Text("$level", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(horizontal = 16.dp))
        OutlinedButton(onClick = { onLevel((level + 1).coerceAtMost(MAX_LEVEL)) }, enabled = level < MAX_LEVEL) { Text("+") }
    }
}

@Composable
fun <T> ChoiceChips(options: List<T>, selected: T, label: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o -> FilterChip(selected = o == selected, onClick = { onSelect(o) }, label = { Text(label(o)) }) }
    }
}

@Composable
fun CenteredMessage(text: String, modifier: Modifier = Modifier, action: Pair<String, () -> Unit>? = null) {
    Column(
        modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyLarge)
        if (action != null) {
            Spacer(Modifier.height(16.dp))
            Button(onClick = action.second) { Text(action.first) }
        }
    }
}

/** Two progress bars, used by duels to show both players' correct answers. */
@Composable
fun RaceBars(me: String, myScore: Int, them: String, theirScore: Int, modifier: Modifier = Modifier) {
    val top = maxOf(myScore, theirScore, 10)
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        RaceRow(me, myScore, top, MaterialTheme.colorScheme.primary)
        RaceRow(them, theirScore, top, MaterialTheme.colorScheme.secondary)
    }
}

@Composable
private fun RaceRow(name: String, score: Int, top: Int, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, Modifier.width(96.dp), maxLines = 1, style = MaterialTheme.typography.labelLarge)
        LinearProgressIndicator(
            progress = { score.toFloat() / top },
            color = color,
            modifier = Modifier.weight(1f).height(12.dp).clip(RoundedCornerShape(6.dp)),
        )
        Text("$score", Modifier.width(36.dp), textAlign = TextAlign.End, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun Countdown(value: Int, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(100), color = MaterialTheme.colorScheme.primaryContainer, modifier = Modifier.width(160.dp).aspectRatio(1f)) {
            Box(contentAlignment = Alignment.Center) {
                Text(if (value > 0) "$value" else "Go", fontSize = 64.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

fun formatMs(ms: Long): String = if (ms <= 0) "–" else "%.1fs".format(ms / 1000.0)
fun formatPercent(fraction: Double): String = "${(fraction * 100).toInt()}%"
