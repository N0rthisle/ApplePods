/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.lightColorScheme as miuixLight
import top.yukonga.miuix.kmp.theme.darkColorScheme as miuixDark

val ColorScheme.sectionHeader: Color get() = onSurfaceVariant

@Composable
fun ApplePodsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    m3eEnabled: Boolean = false,
    content: @Composable () -> Unit
) {
    val colors = if (darkTheme) miuixDark() else miuixLight()
    MiuixTheme(colors = colors) {
        // Existing text and non-app surfaces share the exact same palette and system font.
        val bridge = lightColorScheme(
            primary = colors.primary, onPrimary = colors.onPrimary,
            primaryContainer = colors.tertiaryContainer, onPrimaryContainer = colors.primary,
            secondary = colors.primary, onSecondary = colors.onPrimary,
            secondaryContainer = colors.secondaryContainer,
            onSecondaryContainer = colors.primary,
            background = colors.surface, onBackground = colors.onSurface,
            surface = colors.surfaceContainer, onSurface = colors.onSurface,
            surfaceVariant = colors.surfaceContainer, onSurfaceVariant = colors.onSurfaceVariantSummary,
            surfaceContainer = colors.surface, surfaceContainerHigh = colors.surfaceContainer,
            surfaceDim = colors.secondaryContainer, outline = colors.onSurfaceVariantActions,
            outlineVariant = colors.dividerLine, error = colors.error, onError = colors.onError
        )
        CompositionLocalProvider(LocalDesignSystem provides DesignSystem.Material) {
            MaterialTheme(colorScheme = bridge, typography = SettingsTypography, content = content)
        }
    }
}
