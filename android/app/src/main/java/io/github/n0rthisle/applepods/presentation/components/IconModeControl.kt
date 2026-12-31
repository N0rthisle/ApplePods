/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.components

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import top.yukonga.miuix.kmp.anim.folmeSpring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.squircle.squircleClip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import top.yukonga.miuix.kmp.squircle.addSquircleRect
import top.yukonga.miuix.kmp.squircle.isSquircleEnabled
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Immutable
internal data class IconModeOption<T>(
    val value: T,
    val label: String,
    @param:DrawableRes val icon: Int? = null,
    val enabled: Boolean = true,
)

private const val ModeFadeStartOpacity = 0.82f

internal data class ModeIndicatorSelection(
    val index: Int,
    val fadeInPlace: Boolean = false,
    val positioned: Boolean = true,
)

internal class ModeIndicatorAnimation(initialIndex: Int) {
    val position = Animatable(initialIndex.toFloat())
    val opacity = Animatable(1f)
    val scale = Animatable(1f)
    var selection by mutableStateOf(ModeIndicatorSelection(initialIndex))
    var velocity = 0f

    fun fadesTo(index: Int): Boolean = if (selection.index == index) {
        selection.fadeInPlace
    } else abs(index - selection.index) == 1

    fun opacityAt(index: Int): Float = if (fadesTo(index) &&
        (selection.index != index || !selection.positioned)) {
        minOf(opacity.value, ModeFadeStartOpacity)
    } else opacity.value
}

@Composable
internal fun rememberModeIndicator(
    selectedIndex: Int,
    dampingRatio: Float = 0.82f,
    stiffness: Float = Spring.StiffnessMediumLow,
): ModeIndicatorAnimation {
    val indicator = remember { ModeIndicatorAnimation(selectedIndex) }
    LaunchedEffect(selectedIndex, dampingRatio, stiffness) {
        // Classify by requested selections, never by the spring's in-flight position.
        val previousIndex = indicator.selection.index
        if (previousIndex == selectedIndex) return@LaunchedEffect
        val adjacent = abs(selectedIndex - previousIndex) == 1
        indicator.selection = ModeIndicatorSelection(selectedIndex,
            fadeInPlace = adjacent, positioned = !adjacent)
        if (adjacent) {
            indicator.velocity = 0f
            indicator.position.snapTo(selectedIndex.toFloat())
            indicator.opacity.snapTo(minOf(indicator.opacity.value, ModeFadeStartOpacity))
            indicator.scale.snapTo(minOf(indicator.scale.value, 0.96f))
            indicator.selection = indicator.selection.copy(positioned = true)
        }
        coroutineScope {
            launch {
                indicator.opacity.animateTo(1f,
                    folmeSpring(damping = 1f, response = 0.15f))
            }
            launch {
                indicator.scale.animateTo(1f,
                    folmeSpring(damping = 0.78f, response = 0.23f, visibilityThreshold = 0.001f))
            }
            if (!adjacent) {
                indicator.position.animateTo(
                    targetValue = selectedIndex.toFloat(),
                    animationSpec = spring(dampingRatio = dampingRatio, stiffness = stiffness),
                    initialVelocity = indicator.velocity,
                ) {
                    indicator.velocity = velocity
                }
                indicator.velocity = 0f
            }
        }
    }
    return indicator
}

/** A shared icon strip with its labels below the pill. A missing icon is the off circle. */
@Composable
internal fun <T> IconModeControl(
    options: List<IconModeOption<T>>,
    selected: T?,
    onSelect: (T) -> Unit,
    enabled: Boolean = true,
) {
    if (options.isEmpty()) return
    val density = LocalDensity.current
    val fontScale = density.fontScale
    val availableWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() } - 32.dp
    val layoutDirection = LocalLayoutDirection.current
    val modeShape = rememberModeShape()
    val trackColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    val columns = if (fontScale > 1.3f || availableWidth / options.size < 64.dp) 2 else options.size
    val rows = remember(options, columns) { options.chunked(columns) }
    Column(Modifier.fillMaxWidth().selectableGroup(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        rows.forEachIndexed { rowIndex, row ->
            val selectedIndex = row.indexOfFirst { it.value == selected }
            val indicator = if (selectedIndex >= 0) {
                key(rowIndex, row.size, columns) { rememberModeIndicator(selectedIndex) }
            } else null
            Row(
                Modifier.fillMaxWidth().drawBehind {
                    val height = 64.dp.toPx()
                    modeShape.draw(this, trackColor, size = Size(size.width, height),
                        cornerRadius = height / 2)
                    indicator?.let { animation ->
                        val position = animation.position.value
                        val slotWidth = size.width / row.size
                        val visualIndex = if (layoutDirection == LayoutDirection.Rtl) {
                            row.lastIndex - position
                        } else position
                        val inset = 4.dp.toPx()
                        val baseHeight = height - inset * 2
                        val baseWidth = (slotWidth - inset * 2).coerceAtLeast(0f)
                        val indicatorHeight = baseHeight * animation.scale.value
                        val indicatorWidth = baseWidth * animation.scale.value
                        val radius = minOf(indicatorWidth, indicatorHeight) / 2
                        modeShape.draw(this,
                            color = Color.White.copy(alpha = animation.opacity.value),
                            topLeft = Offset(
                                visualIndex * slotWidth + inset + (baseWidth - indicatorWidth) / 2,
                                inset + (baseHeight - indicatorHeight) / 2,
                            ),
                            size = Size(indicatorWidth, indicatorHeight),
                            cornerRadius = radius,
                        )
                    }
                },
            ) {
                row.forEach { option ->
                    val isSelected = option.value == selected
                    val isEnabled = enabled && option.enabled
                    val iconColor = when {
                        isSelected -> Color.Black
                        else -> MiuixTheme.colorScheme.onSurface
                    }.copy(alpha = if (isEnabled) 1f else 0.35f)
                    Column(
                        Modifier.weight(1f).squircleClip(24.dp)
                            .selectable(selected = isSelected, enabled = isEnabled, role = Role.RadioButton,
                                interactionSource = remember(option.value) { MutableInteractionSource() },
                                indication = null,
                                onClick = { onSelect(option.value) }),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier.fillMaxWidth().height(64.dp).padding(4.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (option.icon != null) {
                                Icon(painterResource(option.icon), contentDescription = null,
                                    tint = iconColor, modifier = Modifier.size(36.dp))
                            } else {
                                Canvas(Modifier.size(32.dp)) {
                                    drawCircle(iconColor, radius = size.minDimension / 2 - 1.5.dp.toPx(),
                                        style = Stroke(2.dp.toPx()))
                                }
                            }
                        }
                        Text(option.label, style = MiuixTheme.textStyles.footnote1,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (isEnabled) 1f else 0.4f),
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp, vertical = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun rememberModeShape(): ModeShape {
    val enabled = isSquircleEnabled()
    return remember(enabled) { ModeShape(enabled) }
}

// Reuse the path as the selected pill changes size and position during a spring.
internal class ModeShape(private val enabled: Boolean) {
    private val path = Path()

    fun draw(scope: DrawScope, color: Color, size: Size, cornerRadius: Float, topLeft: Offset = Offset.Zero) {
        path.reset()
        path.addSquircleRect(size.width, size.height, cornerRadius, squircleEnabled = enabled)
        scope.translate(topLeft.x, topLeft.y) { drawPath(path, color) }
    }
}
