/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.presentation.viewmodel.SecondaryFeatureState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun UpdateHearingTestRoute(viewModel: AirPodsViewModel) {
    val features = viewModel.secondaryFeatures
    val state by features.states.collectAsState(initial = features.currentState)
    UpdateHearingTestScreen(state = state, onEqualizerChanged = features::setHearingTestEqualizer)
}

@Composable
fun UpdateHearingTestScreen(
    state: SecondaryFeatureState,
    onEqualizerChanged: (List<Float>, List<Float>) -> Unit,
) {
    FeaturePageLayout(state, supported = Capability.HEARING_AID in state.capabilities, requiresBridge = true) {
        val settings = state.hearingAid
        if (settings == null) AwaitingAttSettings(state) else {
            Text(stringResource(R.string.hearing_test_value_instruction), style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(horizontal = 16.dp))
            var left by remember(settings.leftEqualizer) { mutableStateOf(settings.leftEqualizer.map { it.toString() }) }
            var right by remember(settings.rightEqualizer) { mutableStateOf(settings.rightEqualizer.map { it.toString() }) }
            fun submit() {
                val leftValues = left.map { it.toFloatOrNull() }
                val rightValues = right.map { it.toFloatOrNull() }
                if (leftValues.all { it != null && it.isFinite() } && rightValues.all { it != null && it.isFinite() }) {
                    onEqualizerChanged(leftValues.filterNotNull(), rightValues.filterNotNull())
                }
            }
            val frequencies = listOf("250 赫兹", "500 赫兹", "1 千赫兹", "2 千赫兹", "3 千赫兹", "4 千赫兹", "6 千赫兹", "8 千赫兹")
            val largeFont = LocalDensity.current.fontScale > 1.3f
            frequencies.forEachIndexed { index, frequency ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(frequency, style = MiuixTheme.textStyles.headline1)
                        val leftField: @Composable (Modifier) -> Unit = { modifier ->
                            TextField(enabled = state.hearingSettingsConfirmed, value = left[index], onValueChange = { text ->
                                left = left.toMutableList().also { it[index] = text }
                                submit()
                            }, label = stringResource(R.string.left), singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = modifier)
                        }
                        val rightField: @Composable (Modifier) -> Unit = { modifier ->
                            TextField(enabled = state.hearingSettingsConfirmed, value = right[index], onValueChange = { text ->
                                right = right.toMutableList().also { it[index] = text }
                                submit()
                            }, label = stringResource(R.string.right), singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = modifier)
                        }
                        if (largeFont) {
                            leftField(Modifier.fillMaxWidth())
                            rightField(Modifier.fillMaxWidth())
                        } else Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            leftField(Modifier.weight(1f))
                            rightField(Modifier.weight(1f))
                        }
                        if (left[index].toFloatOrNull()?.isFinite() != true || right[index].toFloatOrNull()?.isFinite() != true) {
                            Text("请输入有效数值。", style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }
}
