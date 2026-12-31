/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.components
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun StyledSlider(label: String? = null, value: Float, onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    snapPoints: List<Float> = emptyList(), snapThreshold: Float = 0.05f, startIcon: String? = null,
    endIcon: String? = null, startLabel: String? = null, endLabel: String? = null,
    independent: Boolean = false, description: String? = null, enabled: Boolean = true, index: Int = 0, count: Int = 1,
    valueLabel: String? = null) {
    val body: @Composable () -> Unit = {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (label != null) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(label, modifier = Modifier.weight(1f, fill = false), style = MiuixTheme.textStyles.headline1)
                    if (valueLabel != null) {
                        Text(valueLabel, style = MiuixTheme.textStyles.body2,
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                    }
                }
            }
            description?.let { Text(it, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary) }
            Slider(value = value, onValueChange = onValueChange, valueRange = valueRange, enabled = enabled,
                keyPoints = snapPoints.takeIf { it.isNotEmpty() }, magnetThreshold = snapThreshold)
            if (startLabel != null || endLabel != null) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(startLabel.orEmpty(), style = MiuixTheme.textStyles.footnote1)
                Text(endLabel.orEmpty(), style = MiuixTheme.textStyles.footnote1)
            }
        }
    }
    if (independent) Card(Modifier.fillMaxWidth()) { body() } else body()
}
