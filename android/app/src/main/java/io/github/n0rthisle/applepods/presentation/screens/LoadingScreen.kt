/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.presentation.components.LocalPagePadding
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
@Composable
fun LoadingScreen(message: String = "正在读取耳机状态…") {
    Column(Modifier.fillMaxSize().padding(LocalPagePadding.current).padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
        CircularProgressIndicator()
        Text(message, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
    }
}
