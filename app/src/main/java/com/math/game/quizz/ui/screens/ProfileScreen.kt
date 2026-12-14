package com.math.game.quizz.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import android.content.Context
import com.math.game.quizz.auth.GoogleSignIn
import com.math.game.quizz.data.Account
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.network.MatchDto
import com.math.game.quizz.network.UserDto
import com.math.game.quizz.network.userMessage
import com.math.game.quizz.ui.components.CenteredMessage
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.SectionTitle
import com.math.game.quizz.ui.components.StatTile
import com.math.game.quizz.ui.containerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ProfileData(val user: UserDto, val matches: List<MatchDto>)

class ProfileViewModel(private val c: AppContainer) : ViewModel() {
    val account: StateFlow<Account?> = c.settings.account.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private val _data = MutableStateFlow<Remote<ProfileData>>(Remote.Loading)
    val data = _data.asStateFlow()
    val busy = MutableStateFlow(false)
    val message = MutableStateFlow<String?>(null)
    val serverAddress = c.api.baseUrl

    init { refresh() }

    fun refresh() {
        _data.value = Remote.Loading
        viewModelScope.launch {
            _data.value = c.load { ProfileData(c.api.me(), c.api.matches().matches) }
        }
    }

    fun create(name: String) = act {
        val r = c.api.guest(name.trim().ifBlank { null })
        c.settings.saveAccount(Account(r.user.id, r.user.username, r.token))
        refresh()
    }

    fun rename(name: String) = act {
        val u = c.api.rename(name.trim())
        c.settings.account.first()?.let { c.settings.saveAccount(it.copy(username = u.username)) }
        refresh()
    }

    /** Signs in with Google, or with [link] attaches Google to the current guest profile. */
    fun google(activityContext: Context, link: Boolean) = act {
        when (val result = GoogleSignIn.requestIdToken(activityContext)) {
            is GoogleSignIn.Result.Success -> {
                val r = c.api.google(result.idToken, link)
                c.settings.saveAccount(Account(r.user.id, r.user.username, r.token))
                refresh()
            }
            GoogleSignIn.Result.Cancelled -> Unit
            is GoogleSignIn.Result.Failed -> { message.value = result.message }
        }
        Unit
    }

    fun signOut() = viewModelScope.launch {
        runCatching { c.api.logout() } // best effort: forget this phone's token on the server
        c.settings.saveAccount(null)
        _data.value = Remote.NeedProfile
    }

    private fun act(block: suspend () -> Unit) {
        if (busy.value) return
        busy.value = true; message.value = null
        viewModelScope.launch {
            try { block() } catch (e: Exception) { message.value = e.userMessage() } finally { busy.value = false }
        }
    }
}

@Composable
fun ProfileScreen(onBack: () -> Unit) {
    val vm = containerViewModel { ProfileViewModel(it) }
    val data by vm.data.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var renaming by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    val context = LocalContext.current

    ScreenScaffold("Profile", onBack) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val d = data) {
                Remote.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                Remote.NeedProfile -> CreateProfile(
                    busy, message, vm.serverAddress, vm::create,
                    onGoogle = { vm.google(context, link = false) },
                )
                is Remote.Error -> CenteredMessage(d.message, action = "Try again" to vm::refresh)
                is Remote.Ready -> ProfileContent(
                    d.value, message,
                    onRename = { renaming = true },
                    onSignOut = { confirmSignOut = true },
                    onLinkGoogle = { vm.google(context, link = true) },
                    busy = busy,
                )
            }
        }
    }

    if (renaming) {
        NameDialog(
            title = "Change name",
            initial = (data as? Remote.Ready)?.value?.user?.username.orEmpty(),
            onDismiss = { renaming = false },
            onConfirm = { vm.rename(it); renaming = false },
        )
    }
    if (confirmSignOut) {
        AlertDialog(
            onDismissRequest = { confirmSignOut = false },
            title = { Text("Sign out?") },
            text = {
                val linked = (data as? Remote.Ready)?.value?.user?.googleLinked == true
                Text(
                    if (linked) "You can get back in any time with Continue with Google."
                    else "This is a guest profile tied to this phone. If you sign out without linking Google first, you can't get back into it.",
                )
            },
            confirmButton = { TextButton(onClick = { vm.signOut(); confirmSignOut = false }) { Text("Sign out") } },
            dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun CreateProfile(busy: Boolean, message: String?, server: String, onCreate: (String) -> Unit, onGoogle: () -> Unit) {
    var name by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Play online", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "A profile lets you play ranked duels, join leagues, add friends and appear on leaderboards. No email or password needed.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(24.dp))
        OutlinedTextField(
            value = name, onValueChange = { name = it.take(20) },
            label = { Text("Player name (optional)") },
            supportingText = { Text("3 to 20 letters, numbers or _. Leave blank for a random name.") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
        )
        if (message != null) Text(message, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(top = 8.dp))
        Spacer(Modifier.height(16.dp))
        Button(onClick = { onCreate(name) }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(if (busy) "Please wait…" else "Play as guest")
        }
        if (GoogleSignIn.isConfigured) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onGoogle, enabled = !busy, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Continue with Google")
            }
            Text(
                "Use Google to keep your profile when you change phones.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Text("Server: $server", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ProfileContent(
    d: ProfileData,
    message: String?,
    onRename: () -> Unit,
    onSignOut: () -> Unit,
    onLinkGoogle: () -> Unit,
    busy: Boolean,
) {
    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(d.user.username, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            if (message != null) Text(message, color = MaterialTheme.colorScheme.error)
            Spacer(Modifier.height(12.dp))
            val wins = d.matches.count { it.outcome == "win" }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                StatTile("Duel rating", "${d.user.rating}", Modifier.weight(1f))
                StatTile("League", d.user.tier, Modifier.weight(1f))
                StatTile("Wins", "$wins/${d.matches.size}", Modifier.weight(1f))
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = onRename, modifier = Modifier.weight(1f)) { Text("Change name") }
                OutlinedButton(onClick = onSignOut, modifier = Modifier.weight(1f)) { Text("Sign out") }
            }
            if (d.user.googleLinked) {
                Text("Linked to Google", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp))
            } else if (GoogleSignIn.isConfigured) {
                Button(onClick = onLinkGoogle, enabled = !busy, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text("Link Google account")
                }
                Text("Linking keeps your rating, friends and league place if you change phones.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            SectionTitle("Recent duels", Modifier.padding(top = 16.dp))
            if (d.matches.isEmpty()) EmptyNote("No online duels yet.")
        }
        items(d.matches) { m ->
            val change = when {
                !m.ranked -> "friendly"
                m.ratingChange >= 0 -> "+${m.ratingChange}"
                else -> "${m.ratingChange}"
            }
            ListItem(
                headlineContent = { Text("${m.outcome.replaceFirstChar { it.uppercase() }} vs ${m.opponent}") },
                supportingContent = { Text("${m.you} – ${m.opponentScore} · ${m.endedAt.take(10)}") },
                trailingContent = { Text(change, fontWeight = FontWeight.SemiBold) },
            )
        }
    }
}

@Composable
fun NameDialog(title: String, initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit, label: String = "Name") {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { OutlinedTextField(text, { text = it.take(20) }, label = { Text(label) }, singleLine = true) },
        confirmButton = { TextButton(onClick = { onConfirm(text) }, enabled = text.isNotBlank()) { Text("OK") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
