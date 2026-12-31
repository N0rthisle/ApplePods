/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import io.github.n0rthisle.applepods.presentation.components.StyledToggle
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.presentation.components.GlassAction
import io.github.n0rthisle.applepods.presentation.components.LocalPageBackdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole.Primary

@Composable
fun HearingAidScreen(viewModel: AirPodsViewModel, onNavigateHearingAidAdjustments: () -> Unit, onNavigateHearingTest: () -> Unit) {
    val features = viewModel.secondaryFeatures
    val state by features.states.collectAsState(initial = features.currentState)
    var showEnableConfirmation by remember(state.connectionGeneration) { mutableStateOf(false) }
    LaunchedEffect(state.connected, state.connectionGeneration) {
        if (state.connected) viewModel.requestControlReports()
    }
    FeaturePageLayout(state, supported = Capability.HEARING_AID in state.capabilities, requiresBridge = true) {
        val enabled = state.hearingAidEnabled
        if (enabled == null) AwaitingFeatureSettings() else {
            StyledToggle(label = stringResource(R.string.hearing_aid), checked = enabled, enabled = state.canToggleHearingAid,
                description = stringResource(R.string.hearing_aid_description),
                onCheckedChange = { if (it) showEnableConfirmation = true else features.setHearingAidEnabled(false) })
        }
        StyledList {
            StyledListItem(name = stringResource(R.string.adjustments), onClick = onNavigateHearingAidAdjustments)
            StyledListItem(name = stringResource(R.string.update_hearing_test), onClick = onNavigateHearingTest)
        }
    }
    GlassDialog(backdrop = LocalPageBackdrop.current, show = showEnableConfirmation && state.connected, title = "启用助听功能",
        summary = "启用助听功能后，将关闭耳机音频调节和自定义通透模式。",
        onDismissRequest = { showEnableConfirmation = false }) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassAction(text = "取消", modifier = Modifier.weight(1f), onClick = { showEnableConfirmation = false })
            GlassAction(text = "启用", role = Primary, modifier = Modifier.weight(1f), onClick = {
                showEnableConfirmation = false
                features.setHearingAidEnabled(true)
            })
        }
    }
}
