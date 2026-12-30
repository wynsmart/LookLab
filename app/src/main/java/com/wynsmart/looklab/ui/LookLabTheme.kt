package com.wynsmart.looklab.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFFFFB454),
    onPrimary = Color(0xFF2A1800),
    primaryContainer = Color(0xFF4A2F00),
    onPrimaryContainer = Color(0xFFFFDDB5),
    secondary = Color(0xFF8CCFD9),
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF0D4B54),
    onSecondaryContainer = Color(0xFFA9EDF7),
    background = Color(0xFF0F1013),
    onBackground = Color(0xFFE7E1DF),
    surface = Color(0xFF17191D),
    onSurface = Color(0xFFE7E1DF),
    surfaceVariant = Color(0xFF252A30),
    onSurfaceVariant = Color(0xFFC8C6CA),
    outline = Color(0xFF8D9199),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

private val LightColors = lightColorScheme(
    primary = Color(0xFFA65B00),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFFFDCBB),
    onPrimaryContainer = Color(0xFF351A00),
    secondary = Color(0xFF2F6B77),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFB2ECF8),
    onSecondaryContainer = Color(0xFF00363D),
    background = Color(0xFFFAF7F2),
    onBackground = Color(0xFF1F1B16),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1F1B16),
    surfaceVariant = Color(0xFFEEE8DF),
    onSurfaceVariant = Color(0xFF4E4540),
    outline = Color(0xFF80756F),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
)

@Composable
fun LookLabTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        content = content,
    )
}
