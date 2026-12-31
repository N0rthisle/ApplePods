/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.presentation.components.StyledInputField
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
@Composable
fun RenameScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val name = rememberTextFieldState(initialText = state.deviceName)
    val focus = remember { FocusRequester() }
    var submitted by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().secondaryPageScroll().padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Text("耳机名称", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        StyledInputField(name, focus, placeholder = "输入耳机名称")
        TextButton("保存名称", onClick = { viewModel.setName(name.text.toString().trim()); submitted = true },
            enabled = state.isLocallyConnected && name.text.isNotBlank(), modifier = Modifier.fillMaxWidth(), colors = ButtonDefaults.textButtonColorsPrimary())
        if (!state.isLocallyConnected) Text("连接耳机后可以修改名称。", style = MiuixTheme.textStyles.body2)
        if (submitted) Text("名称修改请求已发送。", style = MiuixTheme.textStyles.body2)
    }
}
