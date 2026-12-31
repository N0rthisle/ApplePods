/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.runtime.*
import androidx.compose.ui.res.stringResource
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import io.github.n0rthisle.applepods.presentation.components.StyledSlider
import io.github.n0rthisle.applepods.presentation.components.StyledToggle
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.presentation.viewmodel.LoudSoundReductionAvailability

@Composable
fun AccessibilitySettingsScreen(viewModel: AirPodsViewModel) {
    val features = viewModel.secondaryFeatures
    val state by features.states.collectAsState(initial = features.currentState)
    FeaturePageLayout(state) {
        val speedLabels = listOf(stringResource(R.string.default_option), stringResource(R.string.slower), stringResource(R.string.slowest))
        FeatureChoiceList(stringResource(R.string.press_speed), stringResource(R.string.press_speed_description),
            speedLabels, state.pressSpeed, features::setPressSpeed)
        FeatureChoiceList(stringResource(R.string.press_and_hold_duration), stringResource(R.string.press_and_hold_duration_description),
            speedLabels, state.holdDuration, features::setHoldDuration)

        if (Capability.LISTENING_MODE in state.capabilities && Capability.OVER_EAR !in state.capabilities) {
            val singleBud = state.singleBudNoiseCancellation
            if (singleBud == null) FeatureMessage(stringResource(R.string.noise_cancellation_single_airpod), "正在读取耳机设置。") else StyledToggle(
                title = stringResource(R.string.noise_control), label = stringResource(R.string.noise_cancellation_single_airpod),
                description = stringResource(R.string.noise_cancellation_single_airpod_description), checked = singleBud,
                onCheckedChange = features::setSingleBudNoiseCancellation,
            )
        }
        if (Capability.LOUD_SOUND_REDUCTION in state.capabilities &&
            state.loudSoundReductionAvailability != LoudSoundReductionAvailability.UNAVAILABLE) {
            val reduction = state.loudSoundReduction
            if (reduction == null) FeatureMessage(stringResource(R.string.loud_sound_reduction), "正在读取耳机设置。")
            else StyledToggle(label = stringResource(R.string.loud_sound_reduction),
                description = stringResource(R.string.loud_sound_reduction_description), checked = reduction, enabled = state.reductionConfirmed,
                onCheckedChange = features::setLoudSoundReduction)
        }
        val volume = state.toneVolume
        if (volume == null) FeatureMessage(stringResource(R.string.tone_volume), "正在读取耳机设置。") else {
            var draftVolume by remember(volume) { mutableFloatStateOf(volume) }
            StyledSlider(label = stringResource(R.string.tone_volume), description = stringResource(R.string.tone_volume_description),
                value = draftVolume, onValueChange = { draftVolume = it; features.setToneVolume(it) }, valueRange = 0f..100f,
                snapPoints = listOf(75f), independent = true,
                startLabel = stringResource(R.string.less), endLabel = stringResource(R.string.more))
        }
        if (Capability.SWIPE_FOR_VOLUME in state.capabilities) {
            val swipe = state.volumeSwipeEnabled
            if (swipe == null) FeatureMessage(stringResource(R.string.volume_control), "正在读取耳机设置。") else StyledToggle(
                label = stringResource(R.string.volume_control), description = stringResource(R.string.volume_control_description),
                checked = swipe, onCheckedChange = features::setVolumeSwipeEnabled)
            FeatureChoiceList(stringResource(R.string.volume_swipe_speed), stringResource(R.string.volume_swipe_speed_description),
                listOf(stringResource(R.string.default_option), stringResource(R.string.longer), stringResource(R.string.longest)),
                state.volumeSwipeSpeed?.minus(1), { features.setVolumeSwipeSpeed(it + 1) })
        }
    }
}

@Composable
private fun FeatureChoiceList(title: String, description: String, labels: List<String>, selected: Int?, onSelect: (Int) -> Unit) {
    if (selected == null) FeatureMessage(title, "正在读取耳机设置。") else StyledList(title = title, description = description) {
        labels.forEachIndexed { index, label ->
            StyledListItem(name = label, selected = selected == index, onClick = { onSelect(index) })
        }
    }
}
