package com.math.game.quizz.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.network.LeaderboardResponse
import com.math.game.quizz.ui.components.ChoiceChips
import com.math.game.quizz.ui.components.ScreenScaffold
import com.math.game.quizz.ui.containerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

enum class Board(val api: String, val label: String, val unit: String) {
    SPRINT("sprint", "Sprint", "pts"),
    DAILY("daily", "Daily", "pts"),
    GRID("grid", "Grid", "pts"),
    RECALL("recall", "Recall", "pts"),
    RATING("rating", "Duel rating", ""),
}

enum class Period(val api: String, val label: String) { TODAY("today", "Today"), WEEK("week", "This week"), ALL("all", "All time") }

class LeaderboardViewModel(private val c: AppContainer) : ViewModel() {
    val board = MutableStateFlow(Board.SPRINT)
    val period = MutableStateFlow(Period.WEEK)
    private val _data = MutableStateFlow<Remote<LeaderboardResponse>>(Remote.Loading)
    val data = _data.asStateFlow()
    val myId = MutableStateFlow<String?>(null)

    init { refresh() }

    fun select(b: Board = board.value, p: Period = period.value) {
        board.value = b; period.value = p; refresh()
    }

    fun refresh() {
        _data.value = Remote.Loading
        viewModelScope.launch {
            myId.value = c.settings.account.first()?.userId
            _data.value = c.load { c.api.leaderboard(board.value.api, period.value.api) }
        }
    }
}

@Composable
fun LeaderboardScreen(onBack: () -> Unit, onNeedProfile: () -> Unit) {
    val vm = containerViewModel { LeaderboardViewModel(it) }
    val data by vm.data.collectAsStateWithLifecycle()
    val board by vm.board.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val myId by vm.myId.collectAsStateWithLifecycle()

    ScreenScaffold("Leaderboards", onBack) { padding ->
        Column(Modifier.padding(padding)) {
            ChoiceChips(
                Board.entries, board, { it.label }, { vm.select(b = it) },
                Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            )
            if (board != Board.RATING) {
                ChoiceChips(Period.entries, period, { it.label }, { vm.select(p = it) }, Modifier.padding(horizontal = 16.dp))
            }
            Spacer(Modifier.height(4.dp))
            RemoteContent(data, androidx.compose.foundation.layout.PaddingValues(0.dp), vm::refresh, onNeedProfile) { r ->
                val unit = board.unit.let { if (it.isEmpty()) "" else " $it" }
                val rows = r.entries.map { e ->
                    @Composable { RankRow(e.rank, e.username, "${e.value}$unit", e.userId == myId) }
                }
                SimpleList(rows) {
                    when {
                        r.entries.isEmpty() -> EmptyNote("No scores yet. Play a round to get on the board.")
                        r.me != null && r.entries.none { it.userId == r.me.userId } ->
                            RankRow(r.me.rank, "${r.me.username} (you)", "${r.me.value}$unit", true, Modifier.padding(bottom = 8.dp))
                    }
                }
            }
        }
    }
}
