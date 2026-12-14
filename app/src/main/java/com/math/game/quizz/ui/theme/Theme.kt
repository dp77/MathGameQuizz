package com.math.game.quizz.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val DarkColors = darkColorScheme(
    primary = Teal80,
    onPrimary = Teal10,
    primaryContainer = Teal30,
    onPrimaryContainer = Teal90,
    secondary = Amber80,
    onSecondary = Teal10,
    secondaryContainer = Amber40,
    onSecondaryContainer = Amber90,
    background = Slate10,
    surface = Slate10,
    surfaceVariant = Slate20,
    error = Wrong,
)

private val LightColors = lightColorScheme(
    primary = Teal40,
    onPrimary = Slate99,
    primaryContainer = Teal90,
    onPrimaryContainer = Teal10,
    secondary = Amber40,
    secondaryContainer = Amber90,
    onSecondaryContainer = Teal10,
    background = Slate99,
    surface = Slate99,
    surfaceVariant = Slate95,
    error = Wrong,
)

/** The app keeps its own colours rather than the wallpaper-based dynamic scheme. */
@Composable
fun MathGameQuizzTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = Typography,
        content = content,
    )
}
