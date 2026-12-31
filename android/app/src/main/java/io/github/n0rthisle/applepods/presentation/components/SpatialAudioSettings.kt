/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.viewmodel.SpatialAudioControlState
import io.github.n0rthisle.applepods.utils.SpatialAudioMode
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun SpatialAudioSettings(state: SpatialAudioControlState, onModeChanged: (SpatialAudioMode) -> Unit) {
    val offLabel = stringResource(R.string.spatial_audio_off)
    val fixedLabel = stringResource(R.string.spatial_audio_fixed)
    val headTrackedLabel = stringResource(R.string.spatial_audio_head_tracking)
    val options = remember(state.headTrackingAvailable, offLabel, fixedLabel, headTrackedLabel) {
        listOf(
            IconModeOption(SpatialAudioMode.OFF, offLabel, R.drawable.ic_spatial_audio_off),
            IconModeOption(SpatialAudioMode.FIXED, fixedLabel, R.drawable.ic_spatial_audio_fixed),
            IconModeOption(
                SpatialAudioMode.HEAD_TRACKED,
                headTrackedLabel,
                R.drawable.ic_spatial_audio_head_tracking,
                enabled = state.headTrackingAvailable,
            ),
        )
    }
    Column {
        SectionLabel(stringResource(R.string.spatial_audio))
        IconModeControl(
            options = options,
            selected = state.mode,
            onSelect = onModeChanged,
            enabled = state.controlsEnabled,
        )
        val summary = when {
            state.busy -> "正在切换空间音频…"
            state.error != null -> state.error
            !state.enabled -> "请先在设置页开启空间音频。"
            !state.capabilityChecked -> "请在设置页重新开启空间音频，以检查系统支持。"
            !state.spatializerAvailable -> stringResource(R.string.spatial_audio_platform_unavailable)
            !state.headTrackingAvailable -> stringResource(R.string.spatial_audio_helper_unavailable)
            else -> null
        }
        summary?.let {
            Text(it, style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}
