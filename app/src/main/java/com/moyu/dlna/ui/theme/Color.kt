package com.moyu.dlna.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Primary = Color(0xFF126E64)
val OnPrimary = Color.White
val PrimaryContainer = Color(0xFFD6EDE8)
val OnPrimaryContainer = Color(0xFF0B4C45)

val Secondary = Color(0xFF4A6FA5)
val Background = Color(0xFFF6F8F8)
val Surface = Color(0xFFFFFFFF)
val SurfaceVariant = Color(0xFFEEF3F2)
val OnSurface = Color(0xFF1B2524)
val OnSurfaceVariant = Color(0xFF5B6B68)
val Success = Color(0xFF2E7D5B)
val Error = Color(0xFFB3261E)
val Warning = Color(0xFF9A6700)
val Outline = Color(0xFFDCE5E3)

val DarkPrimary = Color(0xFF81D4C3)
val DarkSuccess = Color(0xFF66BB9A)
val DarkError = Color(0xFFFF8A80)
val DarkWarning = Color(0xFFFFD180)

@Composable
fun successColor(): Color = if (isSystemInDarkTheme()) DarkSuccess else Success

@Composable
fun errorColor(): Color = if (isSystemInDarkTheme()) DarkError else Error

@Composable
fun warningColor(): Color = if (isSystemInDarkTheme()) DarkWarning else Warning
