package com.example.sip0.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFF9ED8C8),
    onPrimary = Color(0xFF07372F),
    primaryContainer = Sip0PrimaryDark,
    onPrimaryContainer = Color(0xFFD9F3EA),
    secondary = Color(0xFFFFB77D),
    onSecondary = Color(0xFF4A2400),
    secondaryContainer = Color(0xFF7A3D0E),
    onSecondaryContainer = Color(0xFFFFE0C2),
    tertiary = Color(0xFF9ECBE0),
    onTertiary = Color(0xFF003545),
    background = Sip0DarkBackground,
    onBackground = Color(0xFFE1E6E2),
    surface = Sip0DarkSurface,
    onSurface = Color(0xFFE1E6E2),
    surfaceVariant = Sip0DarkSurfaceVariant,
    onSurfaceVariant = Color(0xFFC0CBC6),
    outline = Color(0xFF8A9690),
    error = Color(0xFFFFB4AB)
)

private val LightColorScheme = lightColorScheme(
    primary = Sip0Primary,
    onPrimary = Color.White,
    primaryContainer = Sip0PrimaryLight,
    onPrimaryContainer = Sip0PrimaryDark,
    secondary = Sip0Secondary,
    onSecondary = Color.White,
    secondaryContainer = Sip0SecondaryLight,
    onSecondaryContainer = Color(0xFF4A2400),
    tertiary = Color(0xFF2F6F83),
    onTertiary = Color.White,
    background = Sip0Background,
    onBackground = Sip0TextPrimary,
    surface = Sip0Surface,
    onSurface = Sip0TextPrimary,
    surfaceVariant = Sip0SurfaceVariant,
    onSurfaceVariant = Sip0TextSecondary,
    outline = Color(0xFF7D8984),
    error = Color(0xFFBA1A1A)
)

@Composable
fun Sip0Theme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
