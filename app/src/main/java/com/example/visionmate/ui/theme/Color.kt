package com.example.visionmate.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * VisionMate application color palette.
 *
 * All colors are used across the app's Composable UI functions and are wired into the
 * Material 3 [VisionmateTheme] color scheme. The design system is a dark-mode
 * first approach built around cyan/teal accents on near-black backgrounds, optimised
 * for readability in low-light conditions — important for the app's visually impaired
 * target audience.
 *
 * ## Category Overview
 * | Group           | Purpose                                           |
 * |-----------------|---------------------------------------------------|
 * | Backgrounds     | Layered dark surfaces for depth hierarchy         |
 * | Accent          | Cyan/teal highlights for buttons and interactive  |
 * | Gradient        | Start/end points for diagonal gradient fills      |
 * | Text            | Four-tier readability hierarchy                    |
 * | Status          | Semantic feedback colors (success/error/warn/info)|
 * | Glass/Overlay   | Semi-transparent surfaces for modals and overlays |
 */

// ─── Backgrounds ─────────────────────────────────────────────────────────────
/** Deepest background level — the root canvas color used on all full-screen composables. */
val DarkBackground = Color(0xFF0D1117)
/** Second-level surface used on app bars, drawers, and elevated containers. */
val DarkSurface = Color(0xFF161B22)
/** Standard card/container background that floats above [DarkBackground]. */
val DarkCard = Color(0xFF1C2333)
/** Alternative card variant providing a subtle depth step above [DarkCard]. */
val DarkCardVariant = Color(0xFF21262D)
/** Border / divider color used to delineate sections and unfocused input fields. */
val DarkBorder = Color(0xFF30363D)

// ─── Accent Colors ────────────────────────────────────────────────────────────
/** Primary cyan accent — used on focused borders, active icons, and primary buttons. */
val CyanAccent = Color(0xFF00D4FF)
/** Darker shade of the primary cyan, used in pressed states and color scheme containers. */
val CyanAccentDark = Color(0xFF0099CC)
/** Secondary teal accent — pairs with [CyanAccent] in gradients and secondary actions. */
val TealAccent = Color(0xFF00BFA5)
/** Darker shade of the teal accent for pressed/container use. */
val TealAccentDark = Color(0xFF008C7A)

// ─── Gradient Endpoints ───────────────────────────────────────────────────────
/** Start color (cyan) for the main diagonal gradient used on profile avatars and FABs. */
val GradientStart = Color(0xFF00D4FF)
/** End color (teal) for the main diagonal gradient. */
val GradientEnd = Color(0xFF00BFA5)

// ─── Text Colors ──────────────────────────────────────────────────────────────
/** Highest-contrast text — used for primary labels, headings, and input text. */
val TextWhite = Color(0xFFE6EDF3)
/** Secondary text — used for subtitles, hints, and placeholder labels (≈55% brightness). */
val TextSecondary = Color(0xFF8B949E)
/** Tertiary text — used for fine-print, timestamps, and less prominent info. */
val TextTertiary = Color(0xFF6E7681)
/** Muted/disabled text — nearly invisible; used to indicate disabled states. */
val TextMuted = Color(0xFF484F58)

// ─── Status / Semantic Colors ─────────────────────────────────────────────────
/** Green — success, connected, or "on" states (e.g., camera active indicator). */
val StatusGreen = Color(0xFF3FB950)
/** Red — error, failure, or destructive actions (e.g., form validation errors). */
val StatusRed = Color(0xFFF85149)
/** Yellow/amber — warning or pending states (e.g., SMS not configured). */
val StatusYellow = Color(0xFFD29922)
/** Blue — informational highlights or GPS-related status indicators. */
val StatusBlue = Color(0xFF58A6FF)

// ─── Glass / Overlay ──────────────────────────────────────────────────────────
/** Semi-transparent white fill (10%) — used to give frosted-glass look to surfaces. */
val GlassWhite = Color(0x1AFFFFFF)
/** Semi-transparent white border (20%) — outlines glass panels. */
val GlassBorder = Color(0x33FFFFFF)
/** Dark scrim overlay (80% opacity) — used behind modals and bottom sheets. */
val OverlayDark = Color(0xCC0D1117)