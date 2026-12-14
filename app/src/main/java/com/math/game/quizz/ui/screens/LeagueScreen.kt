package com.math.game.quizz.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.network.LeagueResponse
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.containerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class LeagueViewModel(private val c: AppContainer) : ViewModel() {
    private val _data = MutableStateFlow<Remote<LeagueResponse>>(Remote.Loading)
    val data = _data.asStateFlow()
    val myId = MutableStateFlow<String?>(null)

    init { refresh() }

    fun refresh() {
        _data.value = Remote.Loading
        viewModelScope.launch {
            myId.value = c.settings.account.first()?.userId
            _data.value = c.load { c.api.league() }
        }
    }
}

@Composable
fun LeagueScreen(onBack: () -> Unit, onNeedProfile: () -> Unit) {
    val vm = containerViewModel { LeagueViewModel(it) }
    val data by vm.data.collectAsStateWithLifecycle()
    val myId by vm.myId.collectAsStateWithLifecycle()

    ScreenScaffold("League", onBack) { padding ->
        RemoteContent(data, padding, vm::refresh, onNeedProfile) { l ->
            val size = l.members.size
            // Moves happen only in groups of 10 or more; no promotion from the top tier or demotion from the bottom.
            val promote = if (size < 10 || l.tierIndex >= 4) 0 else l.promote
            val demote = if (size < 10 || l.tierIndex == 0) 0 else l.demote
            val rows = l.members.map { m ->
                val badge = when {
                    m.rank <= promote -> "Moving up"
                    demote > 0 && m.rank > size - demote -> "Moving down"
                    else -> null
                }
                @Composable { RankRow(m.rank, m.username, "${m.xp} XP", m.userId == myId, badge = badge) }
            }
            SimpleList(rows) {
                Column(Modifier.fillMaxWidth().padding(bottom = 8.dp)) {
                    Text("${l.tier} league", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(
                        "Earn XP from Sprint, Daily, Grid and Recall. The week ends ${l.endsAt.take(10)}. " +
                            when {
                                size < 10 -> "Groups move once they have 10 players."
                                promote > 0 && demote > 0 -> "The top $promote move up and the bottom $demote move down."
                                promote > 0 -> "The top $promote move up."
                                else -> "This is the top league. The bottom $demote move down."
                            },
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
