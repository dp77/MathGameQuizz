package com.math.game.quizz.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.data.Settings
import com.math.game.quizz.notify.Reminders
import com.math.game.quizz.ui.components.LevelPicker
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.SectionTitle
import com.math.game.quizz.ui.containerViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(private val c: AppContainer) : ViewModel() {
    val settings: StateFlow<Settings?> = c.settings.settings.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    val serverAddress = c.api.baseUrl

    fun update(transform: (Settings) -> Settings) = viewModelScope.launch {
        c.settings.update(transform)
        val s = c.settings.current()
        Reminders.scheduleDaily(c.context, s.reminderOn, s.reminderHour)
    }
}

private fun hourLabel(h: Int): String = when {
    h == 0 -> "12 AM"
    h < 12 -> "$h AM"
    h == 12 -> "12 PM"
    else -> "${h - 12} PM"
}

@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val vm = containerViewModel { SettingsViewModel(it) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var permissionDenied by remember { mutableStateOf(false) }
    val askPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permissionDenied = !granted
        if (granted) vm.update { it.copy(reminderOn = true) }
    }

    ScreenScaffold("Settings", onBack) { padding ->
        val s = settings ?: return@ScreenScaffold
        Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp)) {
            SectionTitle("Play")
            ToggleRow("Sound", "Tones for right and wrong answers.", s.soundOn) { on -> vm.update { it.copy(soundOn = on) } }
            ToggleRow("Vibration", "A short buzz on each answer.", s.hapticsOn) { on -> vm.update { it.copy(hapticsOn = on) } }
            ToggleRow("Adaptive difficulty", "Sprint gets harder as you answer well and easier after misses.", s.adaptive) { on ->
                vm.update { it.copy(adaptive = on) }
            }
            LevelPicker(s.preferredLevel, { level -> vm.update { it.copy(preferredLevel = level) } }, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))

            SectionTitle("Reminders", Modifier.padding(top = 16.dp))
            ToggleRow("Daily reminder", "A nudge if you haven't played the daily workout yet.", s.reminderOn) { on ->
                if (on && Build.VERSION.SDK_INT >= 33 && !Reminders.canNotify(context)) {
                    askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    vm.update { it.copy(reminderOn = on) }
                }
            }
            if (permissionDenied) {
                Text(
                    "Notifications are off for this app. You can turn them on in your phone's settings.",
                    color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            if (s.reminderOn) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("Remind me at", Modifier.weight(1f))
                    OutlinedButton(onClick = { vm.update { it.copy(reminderHour = (it.reminderHour + 23) % 24) } }) { Text("−") }
                    Text(hourLabel(s.reminderHour), style = MaterialTheme.typography.titleMedium)
                    OutlinedButton(onClick = { vm.update { it.copy(reminderHour = (it.reminderHour + 1) % 24) } }) { Text("+") }
                }
            }
            Text(
                "Duel challenges from friends also show as notifications when notifications are allowed.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )

            SectionTitle("About", Modifier.padding(top = 16.dp))
            ListItem(headlineContent = { Text("Server") }, supportingContent = { Text(vm.serverAddress) })
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(subtitle) },
        trailingContent = { Switch(checked = checked, onCheckedChange = onChange) },
    )
}
