package com.moyu.dlna.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LightColors = lightColorScheme(
    primary = Primary,
    onPrimary = OnPrimary,
    primaryContainer = PrimaryContainer,
    onPrimaryContainer = OnPrimaryContainer,
    secondary = Secondary,
    background = Background,
    onBackground = OnSurface,
    surface = Surface,
    onSurface = OnSurface,
    surfaceVariant = SurfaceVariant,
    onSurfaceVariant = OnSurfaceVariant,
    outline = Outline
)

private val DarkColors = darkColorScheme(
    primary = DarkPrimary,
    onPrimary = Color(0xFF00201C),
    primaryContainer = Color(0xFF1B4B44),
    onPrimaryContainer = Color(0xFFB8EDE3),
    secondary = Color(0xFF9DBCF0),
    background = Color(0xFF0F1514),
    onBackground = Color(0xFFE6EFED),
    surface = Color(0xFF17201E),
    onSurface = Color(0xFFE6EFED),
    surfaceVariant = Color(0xFF22302D),
    onSurfaceVariant = Color(0xFFAABBB7),
    outline = Color(0xFF3B4F4B)
)

@Composable
fun MoyuTheme(content: @Composable () -> Unit) {
    val colors = if (isSystemInDarkTheme()) DarkColors else LightColors
    MaterialTheme(
        colorScheme = colors,
        typography = Typography(),
        content = content
    )
}
