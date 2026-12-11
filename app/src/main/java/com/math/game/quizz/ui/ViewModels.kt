package com.math.game.quizz.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.math.game.quizz.MathGameApp
import com.math.game.quizz.data.AppContainer
import com.math.game.quizz.data.Settings

@Composable
fun appContainer(): AppContainer = (LocalContext.current.applicationContext as MathGameApp).container

/** Creates a ViewModel that gets the app container; [key] separates instances of the same class. */
@Composable
inline fun <reified VM : ViewModel> containerViewModel(key: String? = null, crossinline create: (AppContainer) -> VM): VM {
    val container = appContainer()
    return viewModel(key = key, factory = viewModelFactory { initializer { create(container) } })
}

/** Returns a function that plays the right tone and vibration for an answer, following settings. */
@Composable
fun rememberAnswerFeedback(): (Boolean) -> Unit {
    val container = appContainer()
    val settings by container.settings.settings.collectAsStateWithLifecycle(initialValue = Settings())
    val haptics = LocalHapticFeedback.current
    val current by rememberUpdatedState(settings)
    return { correct ->
        if (current.soundOn) { if (correct) container.sounds.correct() else container.sounds.wrong() }
        if (current.hapticsOn) {
            haptics.performHapticFeedback(if (correct) HapticFeedbackType.TextHandleMove else HapticFeedbackType.LongPress)
        }
    }
}

/** Runs [block] each time [id] changes to a non-null value. */
@Composable
fun <T : Any> OnEach(id: T?, block: suspend (T) -> Unit) {
    LaunchedEffect(id) { if (id != null) block(id) }
}
