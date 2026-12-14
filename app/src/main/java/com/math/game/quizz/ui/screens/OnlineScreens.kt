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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.network.ApiException
import com.math.game.quizz.network.userMessage
import com.math.game.quizz.ui.components.CenteredMessage
import kotlinx.coroutines.flow.first

/** Result of loading something from the server. */
sealed interface Remote<out T> {
    data object Loading : Remote<Nothing>
    data object NeedProfile : Remote<Nothing>
    data class Error(val message: String) : Remote<Nothing>
    data class Ready<T>(val value: T) : Remote<T>
}

/** Loads [block] when the player has a profile; a rejected token signs them out. */
suspend fun <T> AppContainer.load(block: suspend () -> T): Remote<T> {
    if (settings.account.first() == null) return Remote.NeedProfile
    return try {
        Remote.Ready(block())
    } catch (e: ApiException) {
        if (e.code == 401) { settings.saveAccount(null); Remote.NeedProfile } else Remote.Error(e.userMessage())
    } catch (e: Exception) {
        Remote.Error(e.userMessage())
    }
}

@Composable
fun <T> RemoteContent(
    remote: Remote<T>,
    padding: PaddingValues,
    onRetry: () -> Unit,
    onNeedProfile: () -> Unit,
    content: @Composable (T) -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(padding)) {
        when (remote) {
            Remote.Loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
            Remote.NeedProfile -> CenteredMessage(
                "Create a profile to see this. It takes one tap and no email.",
                action = "Create profile" to onNeedProfile,
            )
            is Remote.Error -> CenteredMessage(remote.message, action = "Try again" to onRetry)
            is Remote.Ready -> content(remote.value)
        }
    }
}

/** One row of a ranked list; [highlight] marks the player's own row. */
@Composable
fun RankRow(rank: Int, name: String, value: String, highlight: Boolean, modifier: Modifier = Modifier, badge: String? = null) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("#$rank", Modifier.width(48.dp), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            Text(name, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (badge != null) {
                Text(badge, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.secondary)
                Spacer(Modifier.width(8.dp))
            }
            Text(value, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun SimpleList(rows: List<@Composable () -> Unit>, header: @Composable () -> Unit = {}) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { header() }
        items(rows) { it() }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
fun EmptyNote(text: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(text, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
