package com.math.game.quizz.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.network.ChallengesResponse
import com.math.game.quizz.network.FriendsResponse
import com.math.game.quizz.network.userMessage
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.components.SectionTitle
import com.math.game.quizz.ui.containerViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

data class FriendsData(val friends: FriendsResponse, val challenges: ChallengesResponse)

class FriendsViewModel(private val c: AppContainer) : ViewModel() {
    private val _data = MutableStateFlow<Remote<FriendsData>>(Remote.Loading)
    val data = _data.asStateFlow()
    val message = MutableStateFlow<String?>(null)
    private val _openRoom = MutableSharedFlow<String>(extraBufferCapacity = 1)
    /** Room codes to open: a challenge we sent (as host) or one we accepted. */
    val openRoom = _openRoom.asSharedFlow()

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _data.value = c.load {
                coroutineScope {
                    val f = async { c.api.friends() }
                    val ch = async { c.api.challenges() }
                    FriendsData(f.await(), ch.await())
                }
            }
        }
    }

    fun add(username: String) = act {
        val r = c.api.addFriend(username.trim())
        message.value = if (r.status == "accepted") "You're now friends with ${username.trim()}." else "Request sent to ${username.trim()}."
    }
    fun accept(id: String) = act { c.api.acceptFriend(id) }
    fun decline(id: String) = act { c.api.declineFriend(id) }
    fun remove(userId: String) = act { c.api.removeFriend(userId) }
    fun challenge(userId: String) = act { _openRoom.tryEmit(c.api.challenge(userId).code) }
    fun join(code: String) { _openRoom.tryEmit(code) }
    fun cancelChallenge(id: String) = act { c.api.cancelChallenge(id) }

    private fun act(block: suspend () -> Unit) {
        message.value = null
        viewModelScope.launch {
            try { block() } catch (e: Exception) { message.value = e.userMessage() }
            refresh()
        }
    }
}

@Composable
fun FriendsScreen(
    onBack: () -> Unit,
    onNeedProfile: () -> Unit,
    onJoinRoom: (String) -> Unit,
    onHostRoom: (String) -> Unit,
) {
    val vm = containerViewModel { FriendsViewModel(it) }
    val data by vm.data.collectAsStateWithLifecycle()
    val message by vm.message.collectAsStateWithLifecycle()
    var adding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(vm) { vm.openRoom.collect { onJoinRoom(it) } }

    ScreenScaffold("Friends", onBack) { padding ->
        RemoteContent(data, padding, vm::refresh, onNeedProfile) { d ->
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                item {
                    if (message != null) Text(message!!, color = MaterialTheme.colorScheme.secondary, modifier = Modifier.padding(bottom = 8.dp))
                }
                if (d.challenges.incoming.isNotEmpty()) {
                    item { SectionTitle("Duel challenges") }
                    items(d.challenges.incoming) { ch ->
                        ListItem(
                            headlineContent = { Text("${ch.from.username} challenged you") },
                            supportingContent = { Text("Room ${ch.code}") },
                            trailingContent = { TextButton(onClick = { vm.join(ch.code) }) { Text("Play") } },
                        )
                    }
                }
                if (d.challenges.outgoing.isNotEmpty()) {
                    item { SectionTitle("Challenges you sent") }
                    items(d.challenges.outgoing) { ch ->
                        ListItem(
                            headlineContent = { Text("Waiting for ${ch.to.username}") },
                            supportingContent = { Text("Room ${ch.code}") },
                            trailingContent = {
                                Row {
                                    TextButton(onClick = { onHostRoom(ch.code) }) { Text("Open") }
                                    TextButton(onClick = { vm.cancelChallenge(ch.id) }) { Text("Cancel") }
                                }
                            },
                        )
                    }
                }
                if (d.friends.incoming.isNotEmpty()) {
                    item { SectionTitle("Friend requests") }
                    items(d.friends.incoming) { r ->
                        ListItem(
                            headlineContent = { Text(r.user.username) },
                            supportingContent = { Text("Rating ${r.user.rating}") },
                            trailingContent = {
                                Row {
                                    TextButton(onClick = { vm.accept(r.id) }) { Text("Accept") }
                                    TextButton(onClick = { vm.decline(r.id) }) { Text("Decline") }
                                }
                            },
                        )
                    }
                }
                item { SectionTitle("Friends") }
                if (d.friends.friends.isEmpty()) item { EmptyNote("Add a friend by their player name.") }
                items(d.friends.friends) { f ->
                    ListItem(
                        headlineContent = { Text(f.username) },
                        supportingContent = { Text("Rating ${f.rating} · ${f.tier}") },
                        trailingContent = {
                            Row {
                                TextButton(onClick = { vm.challenge(f.id) }) { Text("Duel") }
                                TextButton(onClick = { removing = f.id to f.username }) { Text("Remove") }
                            }
                        },
                    )
                }
                if (d.friends.outgoing.isNotEmpty()) {
                    item { SectionTitle("Requests you sent") }
                    items(d.friends.outgoing) { r ->
                        ListItem(
                            headlineContent = { Text(r.user.username) },
                            trailingContent = { TextButton(onClick = { vm.decline(r.id) }) { Text("Cancel") } },
                        )
                    }
                }
                item {
                    Column(Modifier.padding(top = 16.dp)) {
                        Button(onClick = { adding = true }) { Text("Add friend") }
                    }
                }
            }
        }
    }

    if (adding) {
        NameDialog("Add friend", "", onDismiss = { adding = false }, onConfirm = { vm.add(it); adding = false }, label = "Player name")
    }
    removing?.let { (id, name) ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Remove $name?") },
            text = { Text("You can add each other again later.") },
            confirmButton = { TextButton(onClick = { vm.remove(id); removing = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}
