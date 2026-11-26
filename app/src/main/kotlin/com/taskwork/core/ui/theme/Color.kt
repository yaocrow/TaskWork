package com.taskwork.core.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

// ---- Akane anime palette: warm coral, cream paper, ink navy and eye-colour teal ----
// Every surface/text token is resolved through the active palette. Existing call sites can
// keep using the familiar names while the whole app follows the light/dark setting.

/** Static brand anchors. Gradients stay recognisable in both themes. */
val GradientStart = Color(0xFFF2308A)
val GradientMid = Color(0xFFE82C80)
val GradientEnd = Color(0xFFD11F72)

/** Light-only link anchor used by the non-composable Markdown parser. */
val SkyBlueDeepLight = Color(0xFF0B7C8C)

@Immutable
data class TaskWorkColors(
    val accentPink: Color,
    val accentPinkDeep: Color,
    val primary: Color,
    val onPrimary: Color,
    val primaryContainer: Color,
    val onPrimaryContainer: Color,
    val secondary: Color,
    val onSecondary: Color,
    val secondaryContainer: Color,
    val onSecondaryContainer: Color,
    val tertiary: Color,
    val onTertiary: Color,
    val tertiaryContainer: Color,
    val onTertiaryContainer: Color,
    val background: Color,
    val onBackground: Color,
    val surface: Color,
    val onSurface: Color,
    val surfaceVariant: Color,
    val onSurfaceVariant: Color,
    val outline: Color,
    val error: Color,
    val onError: Color,
    val errorContainer: Color,
    val onErrorContainer: Color,
    val success: Color,
    val successContainer: Color,
    val warning: Color,
    val warningContainer: Color,
    val secondaryDeep: Color,
    val popPink: Color,
    val popCyan: Color,
    val popYellow: Color,
    val popInk: Color
)

internal val LightTaskWorkColors = TaskWorkColors(
    accentPink = Color(0xFFF2308A),
    accentPinkDeep = Color(0xFFD11F72),
    primary = Color(0xFFF2308A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9E8),
    onPrimaryContainer = Color(0xFFA11456),
    secondary = Color(0xFF12A5BC),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9F4F8),
    onSecondaryContainer = Color(0xFF0B7C8C),
    tertiary = Color(0xFFB98A00),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFF3C4),
    onTertiaryContainer = Color(0xFF7A5B00),
    background = Color(0xFFFFF6E9),
    onBackground = Color(0xFF141216),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF141216),
    surfaceVariant = Color(0xFFFFE9F1),
    onSurfaceVariant = Color(0xFF6B665C),
    outline = Color(0xFF141216),
    error = Color(0xFFD22F27),
    onError = Color.White,
    errorContainer = Color(0xFFFFDEDA),
    onErrorContainer = Color(0xFF6F1B18),
    success = Color(0xFF1F7A63),
    successContainer = Color(0xFFD8F3E8),
    warning = Color(0xFF8F5A06),
    warningContainer = Color(0xFFFFF3C4),
    secondaryDeep = Color(0xFF0B7C8C),
    popPink = Color(0xFFF2308A),
    popCyan = Color(0xFF35C8DC),
    popYellow = Color(0xFFF8D838),
    popInk = Color(0xFF141216)
)

internal val DarkTaskWorkColors = TaskWorkColors(
    accentPink = Color(0xFFFF7AB0),
    accentPinkDeep = Color(0xFFFF5C9E),
    primary = Color(0xFFFF7AB0),
    onPrimary = Color(0xFF2D0F1D),
    primaryContainer = Color(0xFF4A2438),
    onPrimaryContainer = Color(0xFFFFD9E8),
    secondary = Color(0xFF6FD6E4),
    onSecondary = Color(0xFF062B30),
    secondaryContainer = Color(0xFF143A40),
    onSecondaryContainer = Color(0xFFB6F1F8),
    tertiary = Color(0xFFFFD08A),
    onTertiary = Color(0xFF3A2A00),
    tertiaryContainer = Color(0xFF4A3518),
    onTertiaryContainer = Color(0xFFFFE9B8),
    background = Color(0xFF17151A),
    onBackground = Color(0xFFF5EFE2),
    surface = Color(0xFF201D24),
    onSurface = Color(0xFFF5EFE2),
    surfaceVariant = Color(0xFF3A2430),
    onSurfaceVariant = Color(0xFFB8B2A6),
    outline = Color(0xFFF5EFE2),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF3A0A08),
    errorContainer = Color(0xFF4E2523),
    onErrorContainer = Color(0xFFFFDAD6),
    success = Color(0xFF7ADDBB),
    successContainer = Color(0xFF1B3B32),
    warning = Color(0xFFFFD08A),
    warningContainer = Color(0xFF4A3518),
    secondaryDeep = Color(0xFF6FD6E4),
    popPink = Color(0xFFFF5C9E),
    popCyan = Color(0xFF35C8DC),
    popYellow = Color(0xFFF8D838),
    popInk = Color(0xFFF5EFE2)
)

internal val LocalTaskWorkColors = staticCompositionLocalOf { LightTaskWorkColors }

// Semantic getters. Reading them inside composition automatically picks the active palette;
// all existing UI code keeps the same names it used before the dark theme existed.
val SakuraPink: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.accentPink
val SakuraPinkDeep: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.accentPinkDeep
val SakuraPinkSoft: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.primaryContainer
val SkyBlue: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.secondary
val SkyBlueDeep: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.secondaryDeep
val SkyBlueSoft: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.secondaryContainer
val Lavender: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.tertiary
val LavenderSoft: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.tertiaryContainer

val MintGreen: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.success
val MintGreenSoft: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.successContainer
val CoralRed: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.error
val CoralRedSoft: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.errorContainer
val HoneyAmber: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.warning
val HoneyAmberSoft: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.warningContainer

val CreamBackground: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.background
val CreamCard: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.surface
val InkPrimary: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.onSurface
val InkSecondary: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.onSurfaceVariant
val SoftOutline: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.outline

val PopPink: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.popPink
val PopCyan: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.popCyan
val PopYellow: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.popYellow
val PopInk: Color
    @Composable @ReadOnlyComposable get() = LocalTaskWorkColors.current.popInk

// Fixed ink for hard shadows and the bottom navigation. Unlike [PopInk], these do not
// invert in dark mode: a pale shadow or nav slab would detach the collage from its depth.
val PopShadow: Color = Color(0xFF141216)
val PopPaper: Color = Color(0xFFF5EFE2)
