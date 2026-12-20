package com.kodbot.companion

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

/** KodBot's mint accent. Kept as the brand color; UI text and icons use the
 * active Material color scheme's primary so light mode keeps contrast. */
internal val CrewGreen = Color(0xFF38D591)

/** True when the active app theme is dark. Set by the root theme wrapper. */
val LocalKodBotDark = staticCompositionLocalOf { true }

fun kodBotDarkColorScheme(): ColorScheme = darkColorScheme(
    primary = CrewGreen,
    onPrimary = Color(0xFF07130D),
    primaryContainer = Color(0xFF123B2A),
    onPrimaryContainer = Color(0xFFB8F5D9),
    secondary = Color(0xFF9AC8B1),
    onSecondary = Color(0xFF0A1F16),
    tertiary = Color(0xFF7FC4E8),
    onTertiary = Color(0xFF06202E),
    background = Color(0xFF101312),
    onBackground = Color(0xFFF2F5F3),
    surface = Color(0xFF191D1B),
    onSurface = Color(0xFFF2F5F3),
    surfaceVariant = Color(0xFF242A27),
    onSurfaceVariant = Color(0xFFB9C3BD),
    outline = Color(0xFF4B5650),
    outlineVariant = Color(0xFF2E3733),
    error = Color(0xFFFF8A80),
    onError = Color(0xFF3A0A08),
    errorContainer = Color(0xFF4A211F),
    onErrorContainer = Color(0xFFFFDAD6),
)

fun kodBotLightColorScheme(): ColorScheme = lightColorScheme(
    primary = Color(0xFF0B7F52),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC9F5DF),
    onPrimaryContainer = Color(0xFF002114),
    secondary = Color(0xFF4C6759),
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFF286486),
    onTertiary = Color(0xFFFFFFFF),
    background = Color(0xFFF5F7F5),
    onBackground = Color(0xFF111714),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF111714),
    surfaceVariant = Color(0xFFE7EEE9),
    onSurfaceVariant = Color(0xFF56615B),
    outline = Color(0xFF7A8680),
    outlineVariant = Color(0xFFC9D3CD),
    error = Color(0xFFB3261E),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

@Composable
fun kbIsDark(): Boolean = LocalKodBotDark.current

@Composable
fun kbWarningAccent(): Color = if (kbIsDark()) Color(0xFFFFC14D) else Color(0xFF8A5A00)

@Composable
fun kbWarningSurface(): Color = if (kbIsDark()) Color(0xFF2A2110) else Color(0xFFFFF4D9)

@Composable
fun kbWarningOnSurface(): Color = if (kbIsDark()) Color(0xFFF4DCAE) else Color(0xFF5C4100)

@Composable
fun kbErrorAccent(): Color = if (kbIsDark()) Color(0xFFFF7A72) else MaterialTheme.colorScheme.error

@Composable
fun kbErrorSurface(): Color = if (kbIsDark()) Color(0xFF2A1715) else Color(0xFFFFE9E7)

@Composable
fun kbErrorOnSurface(): Color = if (kbIsDark()) Color(0xFFFFC1BC) else Color(0xFF8C1D18)

@Composable
fun kbSuccessSurface(): Color = if (kbIsDark()) Color(0xFF153627) else Color(0xFFE3F6EC)

@Composable
fun kbSuccessOnSurface(): Color = if (kbIsDark()) Color(0xFFD6F5E2) else Color(0xFF0B5C3B)

@Composable
fun kbInfoAccent(): Color = if (kbIsDark()) Color(0xFF6CB8FF) else Color(0xFF1D6FB8)

@Composable
fun kbNeutralAccent(): Color = if (kbIsDark()) Color(0xFF9EAAA3) else Color(0xFF5F6B65)
