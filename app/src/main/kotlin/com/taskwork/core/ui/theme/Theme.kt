package com.taskwork.core.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = LightTaskWorkColors.primary,
    onPrimary = LightTaskWorkColors.onPrimary,
    primaryContainer = LightTaskWorkColors.primaryContainer,
    onPrimaryContainer = LightTaskWorkColors.onPrimaryContainer,
    secondary = LightTaskWorkColors.secondary,
    onSecondary = LightTaskWorkColors.onSecondary,
    secondaryContainer = LightTaskWorkColors.secondaryContainer,
    onSecondaryContainer = LightTaskWorkColors.onSecondaryContainer,
    tertiary = LightTaskWorkColors.tertiary,
    onTertiary = LightTaskWorkColors.onTertiary,
    tertiaryContainer = LightTaskWorkColors.tertiaryContainer,
    onTertiaryContainer = LightTaskWorkColors.onTertiaryContainer,
    background = LightTaskWorkColors.background,
    onBackground = LightTaskWorkColors.onBackground,
    surface = LightTaskWorkColors.surface,
    onSurface = LightTaskWorkColors.onSurface,
    surfaceVariant = LightTaskWorkColors.surfaceVariant,
    onSurfaceVariant = LightTaskWorkColors.onSurfaceVariant,
    outline = LightTaskWorkColors.outline,
    error = LightTaskWorkColors.error,
    onError = LightTaskWorkColors.onError,
    errorContainer = LightTaskWorkColors.errorContainer,
    onErrorContainer = LightTaskWorkColors.onErrorContainer
)

private val DarkColors = darkColorScheme(
    primary = DarkTaskWorkColors.primary,
    onPrimary = DarkTaskWorkColors.onPrimary,
    primaryContainer = DarkTaskWorkColors.primaryContainer,
    onPrimaryContainer = DarkTaskWorkColors.onPrimaryContainer,
    secondary = DarkTaskWorkColors.secondary,
    onSecondary = DarkTaskWorkColors.onSecondary,
    secondaryContainer = DarkTaskWorkColors.secondaryContainer,
    onSecondaryContainer = DarkTaskWorkColors.onSecondaryContainer,
    tertiary = DarkTaskWorkColors.tertiary,
    onTertiary = DarkTaskWorkColors.onTertiary,
    tertiaryContainer = DarkTaskWorkColors.tertiaryContainer,
    onTertiaryContainer = DarkTaskWorkColors.onTertiaryContainer,
    background = DarkTaskWorkColors.background,
    onBackground = DarkTaskWorkColors.onBackground,
    surface = DarkTaskWorkColors.surface,
    onSurface = DarkTaskWorkColors.onSurface,
    surfaceVariant = DarkTaskWorkColors.surfaceVariant,
    onSurfaceVariant = DarkTaskWorkColors.onSurfaceVariant,
    outline = DarkTaskWorkColors.outline,
    error = DarkTaskWorkColors.error,
    onError = DarkTaskWorkColors.onError,
    errorContainer = DarkTaskWorkColors.errorContainer,
    onErrorContainer = DarkTaskWorkColors.onErrorContainer
)

@Composable
fun TaskWorkTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val palette = if (darkTheme) DarkTaskWorkColors else LightTaskWorkColors

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            // Edge-to-edge and transparent system bars are configured in MainActivity.
            // Keep the system icons in step with the app's own light/dark choice instead of
            // following only the Android setting.
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(
        LocalTaskWorkColors provides palette,
        LocalContentColor provides palette.onBackground
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = TaskWorkTypography,
            content = content
        )
    }
}
