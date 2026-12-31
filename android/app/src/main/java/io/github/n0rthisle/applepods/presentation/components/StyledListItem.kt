/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

enum class ListItemOrientation { Horizontal, Vertical }
@Composable
fun StyledListItem(modifier: Modifier = Modifier, title: String? = null, name: String,
    onClick: (() -> Unit)?, description: String? = null, height: Dp = 58.dp, enabled: Boolean = true,
    orientation: ListItemOrientation = ListItemOrientation.Horizontal,
    leadingContent: (@Composable () -> Unit)? = null, trailingContent: (@Composable () -> Unit)? = null) {
    Column {
        title?.let { SectionLabel(it) }
        Card(Modifier.fillMaxWidth()) {
            SettingsRow(modifier, name, onClick, description, enabled, null, leadingContent, trailingContent)
        }
    }
}
@Composable
fun StyledListScope.StyledListItem(modifier: Modifier = Modifier, name: String, onClick: (() -> Unit)? = null,
    description: String? = null, enabled: Boolean = onClick != null,
    orientation: ListItemOrientation = ListItemOrientation.Horizontal, selected: Boolean? = null,
    leadingContent: (@Composable () -> Unit)? = null, trailingContent: (@Composable () -> Unit)? = null) {
    SettingsRow(modifier, name, onClick, description, enabled, selected, leadingContent, trailingContent)
}

@Composable
private fun SettingsRow(modifier: Modifier, name: String, onClick: (() -> Unit)?, description: String?,
    enabled: Boolean, selected: Boolean?, leading: (@Composable () -> Unit)?, trailing: (@Composable () -> Unit)?) {
    BasicComponent(
        modifier = modifier.heightIn(min = 56.dp), title = name, summary = description,
        onClick = onClick, enabled = enabled || onClick == null, startAction = leading,
        endActions = {
            when {
                trailing != null -> trailing()
                selected == true -> Icon(Icons.Default.Check, contentDescription = "已选择", tint = MiuixTheme.colorScheme.primary)
                selected == null && onClick != null -> Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "打开", tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
            }
        }
    )
}
