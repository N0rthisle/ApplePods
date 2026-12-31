/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.basic.*

// Apply inside scrollable content so the viewport extends behind the header.
internal val LocalPageBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalPagePadding = staticCompositionLocalOf<PaddingValues> { PaddingValues(0.dp) }

@Composable
fun StyledScaffold(
    modifier: Modifier = Modifier,
    title: String? = null,
    subtitle: String = "",
    showBackButton: Boolean = false,
    onNavigateBack: () -> Unit = {},
    actionButtons: List<@Composable () -> Unit> = emptyList(),
    snackbarHostState: SnackbarHostState = remember { SnackbarHostState() },
    bottomBar: (@Composable (Backdrop?) -> Unit)? = null,
    captureBackdrop: Boolean = true,
    content: @Composable () -> Unit
) {
    val scroll = if (title != null) MiuixScrollBehavior() else null
    val parentBackdrop = LocalPageBackdrop.current
    val hasTopBarGlassControls = title != null && (showBackButton || actionButtons.isNotEmpty())
    val needsOwnBackdrop = bottomBar != null || hasTopBarGlassControls || parentBackdrop == null
    val localBackdrop = if (needsOwnBackdrop && isRuntimeShaderSupported()) {
        rememberLayerBackdrop(backgroundColor = MiuixTheme.colorScheme.surface)
    } else null
    val providedBackdrop = localBackdrop ?: parentBackdrop
    val activeBackdrop = if (captureBackdrop) localBackdrop else null
    Scaffold(
        modifier = modifier.then(if (scroll != null) Modifier.nestedScroll(scroll.nestedScrollConnection) else Modifier),
        contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal),
        topBar = {
            if (title != null) GlassTopAppBar(
                title = title,
                subtitle = subtitle,
                scrollBehavior = scroll,
                backdrop = if (hasTopBarGlassControls) activeBackdrop else null,
                navigationIcon = {
                    if (showBackButton) GlassIconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = { actionButtons.forEach { it() } }
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(Modifier.fillMaxSize()) {
            Box(
                Modifier.matchParentSize()
                    .then(if (activeBackdrop != null) Modifier.layerBackdrop(activeBackdrop) else Modifier)
            ) {
                CompositionLocalProvider(
                    LocalPagePadding provides padding,
                    LocalPageBackdrop provides providedBackdrop,
                    content = content,
                )
            }
            if (bottomBar != null) {
                Box(Modifier.align(Alignment.BottomCenter)) { bottomBar(activeBackdrop) }
            }
        }
    }
}
