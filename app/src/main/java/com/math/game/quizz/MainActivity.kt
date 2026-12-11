package com.math.game.quizz

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.math.game.quizz.ui.AppNavHost
import com.math.game.quizz.ui.theme.MathGameQuizzTheme

class MainActivity : ComponentActivity() {
    private var roomFromLink by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        roomFromLink = roomCode(intent)
        setContent {
            MathGameQuizzTheme {
                AppNavHost(deepLinkRoom = roomFromLink)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        roomFromLink = roomCode(intent)
    }

    /** Challenge links look like mathgamequizz://duel/ABC123. */
    private fun roomCode(intent: Intent?): String? {
        val data = intent?.data ?: return null
        if (data.scheme != "mathgamequizz" || data.host != "duel") return null
        return data.lastPathSegment?.uppercase()
    }
}
