/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.components

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.InfiniteProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.theme.LocalContentColor

@Composable
internal fun GlassAction(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    loading: Boolean = false,
    role: GlassDialogButtonRole = GlassDialogButtonRole.Normal,
) {
    GlassDialogButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled && !loading,
        role = role,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (loading) {
                InfiniteProgressIndicator(
                    color = LocalContentColor.current,
                    size = 16.dp,
                    strokeWidth = 1.8.dp,
                    orbitingDotSize = 1.8.dp,
                )
            }
            Text(text, color = LocalContentColor.current, maxLines = 1)
        }
    }
}

@Composable
internal fun DetailSheet(
    show: Boolean,
    title: String?,
    onDismiss: () -> Unit,
    allowDismiss: Boolean = true,
    actions: @Composable RowScope.() -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    GlassBottomSheet(
        show = show,
        title = title,
        backdrop = LocalPageBackdrop.current,
        onDismissRequest = onDismiss,
        allowDismiss = allowDismiss,
    ) { headerPadding ->
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false)
                    .animateContentSize()
                    .verticalScroll(rememberScrollState()).padding(headerPadding),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                content = content,
            )
            Row(
                Modifier.fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(top = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                content = actions,
            )
        }
    }
}
