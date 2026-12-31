/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.viewmodel.ScopeRestartUiState
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.preference.CheckboxLocation
import top.yukonga.miuix.kmp.preference.CheckboxPreference
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole.Primary
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ScopeRestartDialog(
    state: ScopeRestartUiState,
    onSelected: (String, Boolean) -> Unit,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    DetailSheet(
        show = state.visible,
        title = stringResource(R.string.restart_scopes),
        allowDismiss = !state.busy,
        onDismiss = onDismiss,
        actions = {
            if (state.results != null) {
                GlassAction("完成", onDismiss, Modifier.weight(1f), role = Primary)
            } else {
                GlassAction("取消", onDismiss, Modifier.weight(1f), enabled = !state.busy)
                GlassAction(
                    text = if (state.busy) "重启中…" else "确认重启",
                    onClick = onConfirm,
                    modifier = Modifier.weight(1f),
                    enabled = !state.loading && !state.busy && state.selected.isNotEmpty(),
                    loading = state.busy,
                    role = Primary,
                )
            }
        },
    ) {
        if (state.results == null) {
            Text("选择要通过 Root 重启的作用域软件。重启蓝牙会暂时中断连接。",
                style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
        when {
            state.loading -> Row(
                Modifier.fillMaxWidth().padding(vertical = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                InfiniteProgressIndicator(
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    size = 18.dp,
                    strokeWidth = 1.8.dp,
                    orbitingDotSize = 1.8.dp,
                )
                Text(
                    "正在读取作用域…",
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            state.results != null -> GlassCard(Modifier.fillMaxWidth()) {
                state.results.forEach { BasicComponent(title = it.target.label, summary = it.message) }
            }
            state.targets.isNotEmpty() -> GlassCard(Modifier.fillMaxWidth()) {
                val duplicateLabels = state.targets.groupingBy { it.label }.eachCount()
                state.targets.forEach { target ->
                    CheckboxPreference(
                        title = target.label,
                        checked = target.packageName in state.selected,
                        summary = target.packageName.takeIf { duplicateLabels[target.label] != 1 },
                        onCheckedChange = { onSelected(target.packageName, it) },
                        checkboxLocation = CheckboxLocation.End,
                        enabled = !state.busy,
                    )
                }
            }
        }
        state.message?.let { Text(it, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary) }
    }
}
