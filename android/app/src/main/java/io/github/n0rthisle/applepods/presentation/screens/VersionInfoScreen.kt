/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.presentation.components.*
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
@Composable
fun VersionScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    Column(Modifier.fillMaxSize().secondaryPageScroll().padding(16.dp)) {
        StyledList(title = "固件信息") {
            val versions = listOf(state.version1, state.version2, state.version3)
            val shown = if (Capability.OVER_EAR in state.capabilities) {
                versions.filter(String::isNotBlank).distinct().ifEmpty { listOf("") }
            } else versions
            shown.forEachIndexed { index, version ->
                StyledListItem(name = "版本 ${index+1}", description = version.ifBlank { "等待耳机返回版本信息" })
            }
        }
    }
}
