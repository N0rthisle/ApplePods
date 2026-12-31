/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.components.StyledSlider
import io.github.n0rthisle.applepods.presentation.components.StyledToggle
import io.github.n0rthisle.applepods.presentation.viewmodel.AudioAdjustmentsState

@Composable
internal fun AudioAdjustmentsEditor(
    settings: AudioAdjustmentsState,
    enabled: Boolean,
    onSettingsChange: (AudioAdjustmentsState) -> Unit,
) {
    var draft by remember(settings) { mutableStateOf(settings) }
    fun update(next: AudioAdjustmentsState) {
        draft = next
        onSettingsChange(next)
    }
    StyledSlider(enabled = enabled, label = stringResource(R.string.amplification), valueRange = -1f..1f,
        value = draft.amplification, onValueChange = { update(draft.copy(amplification = it)) }, independent = true,
        startLabel = stringResource(R.string.less), endLabel = stringResource(R.string.more))
    StyledSlider(enabled = enabled, label = stringResource(R.string.balance), valueRange = -1f..1f,
        value = draft.balance, onValueChange = { update(draft.copy(balance = it)) }, independent = true,
        snapPoints = listOf(-1f, 0f, 1f), startLabel = stringResource(R.string.left), endLabel = stringResource(R.string.right))
    StyledSlider(enabled = enabled, label = stringResource(R.string.tone), valueRange = -1f..1f,
        value = draft.tone, onValueChange = { update(draft.copy(tone = it)) }, independent = true,
        startLabel = stringResource(R.string.darker), endLabel = stringResource(R.string.brighter))
    StyledSlider(enabled = enabled, label = stringResource(R.string.ambient_noise_reduction), valueRange = 0f..1f,
        value = draft.ambientNoiseReduction, onValueChange = { update(draft.copy(ambientNoiseReduction = it)) }, independent = true,
        startLabel = stringResource(R.string.less), endLabel = stringResource(R.string.more))
    StyledToggle(enabled = enabled, label = stringResource(R.string.conversation_boost), checked = draft.conversationBoost,
        description = stringResource(R.string.conversation_boost_description),
        onCheckedChange = { update(draft.copy(conversationBoost = it)) })
}
