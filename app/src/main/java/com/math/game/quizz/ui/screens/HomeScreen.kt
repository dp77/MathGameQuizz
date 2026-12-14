package com.math.game.quizz.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.Account
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.data.Days
import com.math.game.quizz.data.GameMode
import com.math.game.quizz.data.Settings
import com.math.game.quizz.engine.GridDifficulty
import com.math.game.quizz.engine.StreakLogic
import com.math.game.quizz.ui.Routes
import com.math.game.quizz.ui.components.ChoiceChips
import com.math.game.quizz.ui.components.LevelPicker
import com.math.game.quizz.ui.components.ModeCard
import com.math.game.quizz.ui.components.SectionTitle
import com.math.game.quizz.ui.components.StatTile
import com.math.game.quizz.ui.containerViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class HomeUiState(
    val settings: Settings = Settings(),
    val streak: Int = 0,
    val freezes: Int = 0,
    val dailyDone: Boolean = false,
    val botRating: Int = 1000,
    val sprintBest: Int? = null,
    val account: Account? = null,
)

class HomeViewModel(private val c: AppContainer) : ViewModel() {
    val state: StateFlow<HomeUiState> = combine(
        c.settings.settings, c.settings.streak, c.settings.botRating, c.settings.account, c.sessions.sessions,
    ) { settings, streak, rating, account, sessions ->
        val today = Days.today()
        HomeUiState(
            settings = settings,
            streak = StreakLogic.displayed(streak, today),
            freezes = streak.freezes,
            dailyDone = StreakLogic.doneToday(streak, today),
            botRating = rating,
            sprintBest = sessions.filter { it.mode == GameMode.SPRINT }.maxOfOrNull { it.score },
            account = account,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

    fun setLevel(level: Int) = viewModelScope.launch { c.settings.update { it.copy(preferredLevel = level) } }
}

@Composable
fun HomeScreen(onNavigate: (Any) -> Unit) {
    val vm = containerViewModel { HomeViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    var gridDifficulty by remember { mutableStateOf(GridDifficulty.MEDIUM) }
    var joinDialog by remember { mutableStateOf(false) }
    val level = state.settings.preferredLevel

    Scaffold { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(Modifier.statusBarsPadding()) {
                    Text("MathGameQuizz", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    Text(
                        state.account?.let { "Signed in as ${it.username}" } ?: "Playing offline",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        StatTile("Day streak", "${state.streak}", Modifier.weight(1f))
                        StatTile("Freezes", "${state.freezes}", Modifier.weight(1f))
                        StatTile("Duel rating", "${state.botRating}", Modifier.weight(1f))
                    }
                }
            }
            item {
                SectionTitle("Today")
                ModeCard(
                    "Daily Workout",
                    if (state.dailyDone) "Done for today. Come back tomorrow to keep your streak."
                    else "Three short rounds, the same for everyone today. Finish to keep your streak.",
                    onClick = { onNavigate(Routes.Daily) },
                    badge = if (state.dailyDone) "Done" else "Go",
                    highlighted = !state.dailyDone,
                )
            }
            item {
                SectionTitle("Solo")
                LevelPicker(level, vm::setLevel, Modifier.fillMaxWidth().padding(bottom = 8.dp))
            }
            item {
                ModeCard(
                    "Sprint", "Answer as many as you can in 60 seconds.",
                    onClick = { onNavigate(Routes.Sprint(level)) },
                    badge = state.sprintBest?.let { "Best $it" },
                )
            }
            item { ModeCard("Practice", "Pick operations and drill at your own pace.", onClick = { onNavigate(Routes.PracticeSetup) }) }
            item {
                ModeCard(
                    "Grid Puzzle", "Fill the blanks so every row and column adds up.",
                    onClick = { onNavigate(Routes.Grid(gridDifficulty.name)) }, badge = gridDifficulty.label,
                )
                ChoiceChips(GridDifficulty.entries, gridDifficulty, { it.label }, { gridDifficulty = it }, Modifier.padding(top = 6.dp))
            }
            item { ModeCard("Recall", "Numbers flash one by one. Keep the running total.", onClick = { onNavigate(Routes.Recall(level)) }) }
            item {
                SectionTitle("Duels")
                ModeCard("Duel vs Bot", "Race a practice opponent matched to your rating.", onClick = { onNavigate(Routes.BotDuel) })
            }
            item { ModeCard("Ranked duel", "Play someone online at your level.", onClick = { onNavigate(Routes.OnlineDuel("ranked")) }) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ModeCard("Create room", "Get a code for a friend.", onClick = { onNavigate(Routes.OnlineDuel("host")) }, Modifier.weight(1f))
                    ModeCard("Join room", "Enter a friend's code.", onClick = { joinDialog = true }, Modifier.weight(1f))
                }
            }
            item {
                SectionTitle("Community")
                ModeCard("Leaderboards", "Top scores this week and all time.", onClick = { onNavigate(Routes.Leaderboard) })
            }
            item { ModeCard("League", "Climb a weekly group of 30 players.", onClick = { onNavigate(Routes.League) }) }
            item { ModeCard("Friends", "Add friends and send duel challenges.", onClick = { onNavigate(Routes.Friends) }) }
            item {
                SectionTitle("You")
                ModeCard("Stats", "Accuracy and speed over time.", onClick = { onNavigate(Routes.Stats) })
            }
            item { ModeCard("Profile", state.account?.username ?: "Create a profile to play online.", onClick = { onNavigate(Routes.Profile) }) }
            item { ModeCard("Settings", "Sound, vibration and reminders.", onClick = { onNavigate(Routes.Settings) }) }
        }
    }

    if (joinDialog) {
        var code by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { joinDialog = false },
            title = { Text("Join a room") },
            text = {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.uppercase().filter(Char::isLetterOrDigit).take(6) },
                    label = { Text("Room code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Characters),
                )
            },
            confirmButton = {
                TextButton(enabled = code.length == 6, onClick = {
                    joinDialog = false
                    onNavigate(Routes.OnlineDuel("join", code))
                }) { Text("Join") }
            },
            dismissButton = { TextButton(onClick = { joinDialog = false }) { Text("Cancel") } },
        )
    }
}
