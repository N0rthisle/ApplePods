/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.components

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.NoiseControlMode
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun NoiseControlSettings(
    showOffListeningMode: Boolean,
    noiseControlMode: NoiseControlMode?,
    onNoiseControlModeChanged: (NoiseControlMode) -> Unit,
    supportsAdaptive: Boolean = true,
    enabled: Boolean = true,
    adaptiveStrength: Float? = null,
    onAdaptiveStrengthChanged: (Float) -> Unit = {},
) {
    Column {
        SectionLabel("聆听模式")
        if (supportsAdaptive) {
            AdaptiveListeningModeControl(
                showOffListeningMode = showOffListeningMode,
                selected = noiseControlMode,
                adaptiveStrength = adaptiveStrength,
                onSelect = onNoiseControlModeChanged,
                onAdaptiveStrengthChanged = onAdaptiveStrengthChanged,
                enabled = enabled && noiseControlMode != null,
            )
        } else {
            val options = remember(showOffListeningMode) {
                buildList {
                    if (showOffListeningMode) add(IconModeOption(NoiseControlMode.OFF, "关闭"))
                    add(IconModeOption(NoiseControlMode.TRANSPARENCY, "通透模式", R.drawable.transparency))
                    add(IconModeOption(NoiseControlMode.NOISE_CANCELLATION, "降噪", R.drawable.noise_cancellation))
                }
            }
            IconModeControl(options, noiseControlMode, onNoiseControlModeChanged,
                enabled = enabled && noiseControlMode != null)
        }
        if (noiseControlMode == null || (noiseControlMode == NoiseControlMode.OFF && !showOffListeningMode)) {
            Text(if (noiseControlMode == null) "正在读取耳机的聆听模式" else "当前处于关闭模式，请选择聆听模式。",
                style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}
