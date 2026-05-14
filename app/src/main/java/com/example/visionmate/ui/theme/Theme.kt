package com.example.visionmate.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/**
 * Material 3 dark color scheme for VisionMate.
 *
 * Maps the app's custom palette (defined in [Color]) onto the Material 3 role system.
 * Every role used by Material components (buttons, cards, dialogs, etc.) is
 * overridden here so that the entire UI respects the dark cyan/teal theme without
 * needing per-component color overrides.
 *
 * This is private — consumed only by [VisionmateTheme].
 */
private val VisionMateDarkScheme = darkColorScheme(
    primary = CyanAccent,
    onPrimary = DarkBackground,
    primaryContainer = CyanAccentDark,
    onPrimaryContainer = TextWhite,
    secondary = TealAccent,
    onSecondary = DarkBackground,
    secondaryContainer = TealAccentDark,
    onSecondaryContainer = TextWhite,
    tertiary = StatusBlue,
    onTertiary = DarkBackground,
    background = DarkBackground,
    onBackground = TextWhite,
    surface = DarkSurface,
    onSurface = TextWhite,
    surfaceVariant = DarkCard,
    onSurfaceVariant = TextSecondary,
    outline = DarkBorder,
    outlineVariant = TextMuted,
    error = StatusRed,
    onError = TextWhite,
    errorContainer = Color(0xFF93000A),
    onErrorContainer = TextWhite,
    inverseSurface = TextWhite,
    inverseOnSurface = DarkBackground,
    scrim = OverlayDark
)

/**
 * Root Compose theme wrapper for VisionMate.
 *
 * Wraps [content] in [MaterialTheme] using [VisionMateDarkScheme] and [Typography].
 * Also applies the dark status-bar and navigation-bar appearance via [SideEffect] so
 * that system UI chrome matches the in-app dark background.
 *
 * **Usage:** Wrap the entire composable tree inside [MainActivity.setContent] with this
 * theme so that every [MaterialTheme.colorScheme] and [MaterialTheme.typography] call
 * automatically picks up the VisionMate design tokens.
 *
 * @param content The composable content to be themed.
 */
@Composable
fun VisionmateTheme(
    content: @Composable () -> Unit
) {
    val colorScheme = VisionMateDarkScheme
    val view = LocalView.current

    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = false
            insetsController.isAppearanceLightNavigationBars = false
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}