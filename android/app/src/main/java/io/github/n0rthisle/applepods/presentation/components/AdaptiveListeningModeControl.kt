/*
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import top.yukonga.miuix.kmp.anim.folmeSpring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import top.yukonga.miuix.kmp.squircle.squircleBackground
import androidx.compose.material3.Slider
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.squircle.squircleClip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.NoiseControlMode
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tanh
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Stable mode anchors with an adaptive-only rail and a persistent selection capsule. */
@Composable
internal fun AdaptiveListeningModeControl(
    showOffListeningMode: Boolean,
    selected: NoiseControlMode?,
    adaptiveStrength: Float?,
    onSelect: (NoiseControlMode) -> Unit,
    onAdaptiveStrengthChanged: (Float) -> Unit,
    enabled: Boolean,
) {
    val options = remember(showOffListeningMode) {
        buildList {
            if (showOffListeningMode) add(IconModeOption(NoiseControlMode.OFF, "关闭"))
            add(IconModeOption(NoiseControlMode.TRANSPARENCY, "通透模式", R.drawable.transparency))
            add(IconModeOption(NoiseControlMode.ADAPTIVE, "自适应", R.drawable.adaptive))
            add(IconModeOption(NoiseControlMode.NOISE_CANCELLATION, "降噪", R.drawable.noise_cancellation))
        }
    }
    val adaptiveSelected = selected == NoiseControlMode.ADAPTIVE
    val selectedIndex = options.indexOfFirst { it.value == selected }
    val indicator = if (selectedIndex >= 0) {
        key(showOffListeningMode) {
            rememberModeIndicator(selectedIndex, dampingRatio = 0.60f, stiffness = 260f)
        }
    } else null
    val railTarget = if (adaptiveSelected) 1f else 0f
    val railSpring = remember { folmeSpring<Float>(damping = 0.9f, response = 0.34f) }
    val railRevealState = animateFloatAsState(
        targetValue = railTarget,
        animationSpec = railSpring,
        label = "adaptiveRailReveal",
    )
    val adaptiveAnchorState = animateFloatAsState(
        targetValue = railTarget,
        animationSpec = if (indicator?.fadesTo(selectedIndex) == true) snap() else railSpring,
        label = "adaptiveThumbAnchor",
    )
    val interaction = remember { MutableInteractionSource() }
    val dragging by interaction.collectIsDraggedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val gestureScaleState = animateFloatAsState(
        targetValue = if (adaptiveSelected && (dragging || pressed)) 1.04f else 1f,
        animationSpec = remember { folmeSpring(damping = 0.8f, response = 0.20f, visibilityThreshold = 0.001f) },
        label = "adaptiveTouch",
    )
    var draft by remember { mutableFloatStateOf(adaptiveStrength ?: 0f) }
    var editing by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(false) }
    // Preserve a drag through delayed device echoes and keep its value across mode changes.
    LaunchedEffect(adaptiveStrength, editing, enabled, pending, adaptiveSelected) {
        if (!enabled || adaptiveStrength == null) {
            editing = false
            pending = false
        } else if (!editing || !adaptiveSelected) {
            editing = false
            if (pending) delay(750)
            draft = adaptiveStrength.coerceIn(0f, 100f)
            pending = false
        }
    }
    val density = LocalDensity.current
    val availableWidth = with(density) { LocalWindowInfo.current.containerSize.width.toDp() } - 32.dp
    val layoutDirection = LocalLayoutDirection.current
    val modeShape = rememberModeShape()
    val trackColor = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.09f)
    val adaptiveTrackColor = MiuixTheme.colorScheme.onSurface
    val endpointColor = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.45f else 0.2f)
    val compact = showOffListeningMode && availableWidth < 320.dp
    val sideWidth = if (compact) 56.dp else if (showOffListeningMode) 64.dp else 72.dp
    val thumbWidth = if (compact) 48.dp else 64.dp
    val thumbHeight = if (compact) 36.dp else 48.dp
    val trackHeight = 56.dp
    val endInset = (trackHeight - thumbHeight) / 2
    val endThumbWidth = maxOf(thumbHeight, thumbWidth - endInset * 2)
    val endContentWidth = endThumbWidth + endInset * 2
    val targetsBuffer = remember { FloatArray(4) }
    fun modeContentWidth(index: Int) =
        if (index == 0 || index == options.lastIndex) endContentWidth else thumbWidth

    Column(Modifier.fillMaxWidth().selectableGroup()) {
        Row(
            Modifier.fillMaxWidth().height(trackHeight)
                .squircleBackground(trackColor, trackHeight / 2).drawBehind {
                    val animation = indicator ?: return@drawBehind
                    val fadeInPlace = animation.fadesTo(selectedIndex)
                    val progress = railRevealState.value.coerceIn(0f, 1f)
                    val anchorProgress = if (fadeInPlace) railTarget else adaptiveAnchorState.value.coerceIn(0f, 1f)
                    val sideWidthPx = sideWidth.toPx()
                    val adaptiveWidthPx = (size.width - sideWidthPx * (options.size - 1)).coerceAtLeast(0f)
                    val inset = 4.dp.toPx()
                    val thumbWidthPx = thumbWidth.toPx()
                    val count = options.size
                    var start = 0f
                    for (index in 0 until count) {
                        val option = options[index]
                        val adaptive = option.value == NoiseControlMode.ADAPTIVE
                        val width = if (adaptive) adaptiveWidthPx else sideWidthPx
                        if (adaptive && adaptiveSelected) {
                            val areaLeft = if (layoutDirection == LayoutDirection.Rtl) size.width - start - width else start
                            modeShape.draw(this, adaptiveTrackColor.copy(alpha = 0.06f * progress),
                                topLeft = Offset(areaLeft, 0f), size = Size(width, size.height),
                                cornerRadius = size.height / 2)
                            val startX = if (layoutDirection == LayoutDirection.Rtl) areaLeft + width - 25.dp.toPx() else areaLeft + 25.dp.toPx()
                            val endX = if (layoutDirection == LayoutDirection.Rtl) areaLeft + 25.dp.toPx() else areaLeft + width - 25.dp.toPx()
                            val color = endpointColor.copy(alpha = endpointColor.alpha * progress)
                            drawNoiseAmountIcon(color, true, Offset(startX, size.height / 2))
                            drawNoiseAmountIcon(color, false, Offset(endX, size.height / 2))
                        }
                        val fraction = if (adaptiveStrength == null) 0.5f else (100f - draft) / 100f
                        val contentHalfWidth = modeContentWidth(index).toPx() / 2
                        val normalCenter = when (option.value) {
                            NoiseControlMode.OFF, NoiseControlMode.TRANSPARENCY -> start + contentHalfWidth
                            NoiseControlMode.NOISE_CANCELLATION -> start + width - contentHalfWidth
                            NoiseControlMode.ADAPTIVE -> start + width / 2
                        }
                        val sliderCenter = start + inset + thumbWidthPx / 2 +
                            (width - inset * 2 - thumbWidthPx).coerceAtLeast(0f) * fraction
                        val center = normalCenter + if (adaptive) (sliderCenter - normalCenter) * anchorProgress else 0f
                        targetsBuffer[index] = if (layoutDirection == LayoutDirection.Rtl) size.width - center else center
                        start += width
                    }
                    // Extrapolate the center past an end mode so the spring can rebound.
                    val position = if (fadeInPlace) selectedIndex.toFloat() else animation.position.value
                    val lower = floor(position).toInt().coerceIn(0, count - 2)
                    val upper = lower + 1
                    val fraction = position - lower
                    val rawCenter = targetsBuffer[lower] + (targetsBuffer[upper] - targetsBuffer[lower]) * fraction
                    val distanceToEnd = minOf(position, (count - 1) - position)
                    val endProgress = (1f - distanceToEnd).coerceIn(0f, 1f)
                    val width = lerp(thumbWidth, endThumbWidth, endProgress).toPx()
                    val height = thumbHeight.toPx()
                    val firstTarget = targetsBuffer[0]
                    val lastTarget = targetsBuffer[count - 1]
                    val firstCenter = minOf(firstTarget, lastTarget)
                    val lastCenter = maxOf(firstTarget, lastTarget)
                    // Let the capsule cross the track edge into the page gutter, without
                    // clipping it at the track or letting it hit the screen edge.
                    val overflow = 12.dp.toPx()
                    val centerX = when {
                        rawCenter < firstCenter -> firstCenter - overflow * tanh((firstCenter - rawCenter) / overflow)
                        rawCenter > lastCenter -> lastCenter + overflow * tanh((rawCenter - lastCenter) / overflow)
                        else -> rawCenter
                    }
                    modeShape.draw(this, Color.White.copy(alpha = animation.opacityAt(selectedIndex)),
                        topLeft = Offset(centerX - width / 2, (size.height - height) / 2),
                        size = Size(width, height), cornerRadius = height / 2)
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            options.forEachIndexed { index, option ->
                val isAdaptive = option.value == NoiseControlMode.ADAPTIVE
                if (isAdaptive && adaptiveSelected) {
                    AdaptiveListeningSlider(
                        strength = adaptiveStrength?.let { draft },
                        enabled = enabled,
                        onValueChange = {
                            editing = true
                            pending = true
                            draft = it
                            onAdaptiveStrengthChanged(it)
                        },
                        onValueChangeFinished = {
                            if (adaptiveStrength != null) onAdaptiveStrengthChanged(draft)
                            editing = false
                        },
                        interaction = interaction,
                        thumbWidth = thumbWidth,
                        compact = compact,
                        gestureScaleState = gestureScaleState,
                        modifier = Modifier.weight(1f).graphicsLayer { alpha = railRevealState.value.coerceIn(0f, 1f) },
                    )
                } else {
                    ListeningModeButton(
                        option, selected, enabled,
                        modifier = if (isAdaptive) Modifier.weight(1f) else Modifier.width(sideWidth),
                        contentWidth = modeContentWidth(index),
                        onSelect = onSelect,
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            options.forEachIndexed { index, option ->
                val adaptive = option.value == NoiseControlMode.ADAPTIVE
                val labelOffset = (modeContentWidth(index) - thumbWidth) / 2
                Box(
                    if (adaptive) Modifier.weight(1f) else Modifier.width(sideWidth),
                    contentAlignment = when (option.value) {
                        NoiseControlMode.NOISE_CANCELLATION -> Alignment.TopEnd
                        NoiseControlMode.ADAPTIVE -> Alignment.TopCenter
                        else -> Alignment.TopStart
                    },
                ) {
                    ModeLabel(option.label, selected == option.value, enabled,
                        (if (adaptive) Modifier.fillMaxWidth() else Modifier.width(thumbWidth))
                            .selectable(selected = selected == option.value, enabled = enabled,
                                role = Role.RadioButton, onClick = { onSelect(option.value) })
                            .offset(x = if (index == options.lastIndex) -labelOffset else labelOffset))
                }
            }
        }
        if (adaptiveSelected && adaptiveStrength == null) {
            Text("正在读取自适应音频调节值", style = MiuixTheme.textStyles.footnote2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
    }
}

@Composable
private fun ListeningModeButton(
    option: IconModeOption<NoiseControlMode>,
    selected: NoiseControlMode?,
    enabled: Boolean,
    modifier: Modifier,
    contentWidth: Dp,
    onSelect: (NoiseControlMode) -> Unit,
) {
    val foreground = (if (selected == option.value) Color.Black else MiuixTheme.colorScheme.onSurface)
        .copy(alpha = if (enabled) 1f else 0.35f)
    Box(
        modifier.height(56.dp)
            .selectable(selected = selected == option.value, enabled = enabled, role = Role.RadioButton,
                interactionSource = remember(option.value) { MutableInteractionSource() }, indication = null,
                onClick = { onSelect(option.value) })
            .semantics { contentDescription = option.label },
        contentAlignment = when (option.value) {
            NoiseControlMode.NOISE_CANCELLATION -> Alignment.CenterEnd
            NoiseControlMode.ADAPTIVE -> Alignment.Center
            else -> Alignment.CenterStart
        },
    ) {
        Box(Modifier.width(contentWidth).fillMaxHeight(), contentAlignment = Alignment.Center) {
            if (option.icon == null) {
                Canvas(Modifier.size(22.dp)) {
                    drawCircle(foreground, radius = size.minDimension / 2 - 1.dp.toPx(),
                        style = Stroke(1.8.dp.toPx()))
                }
            } else {
                Icon(painterResource(option.icon), contentDescription = null, tint = foreground,
                    modifier = Modifier.size(26.dp))
            }
        }
    }
}

@Composable
private fun ModeLabel(text: String, selected: Boolean, enabled: Boolean, modifier: Modifier) {
    Text(text, style = MiuixTheme.textStyles.footnote1,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.4f),
        textAlign = TextAlign.Center, modifier = modifier.padding(vertical = 8.dp))
}

@Composable
private fun AdaptiveListeningSlider(
    strength: Float?,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    onValueChangeFinished: () -> Unit,
    interaction: MutableInteractionSource,
    thumbWidth: Dp,
    compact: Boolean,
    gestureScaleState: State<Float>,
    modifier: Modifier,
) {
    Box(
        modifier.height(56.dp).squircleClip(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        val thumb: @Composable () -> Unit = {
            Box(Modifier.width(thumbWidth).height(48.dp), contentAlignment = Alignment.Center) {
                Icon(painterResource(R.drawable.adaptive), contentDescription = null,
                    tint = Color.Black.copy(alpha = if (enabled) 1f else 0.35f),
                    modifier = Modifier.size(if (compact) 22.dp else 26.dp)
                        .graphicsLayer {
                            val s = gestureScaleState.value
                            scaleX = s
                            scaleY = s
                        })
            }
        }
        if (strength == null) {
            Box(Modifier.fillMaxSize().semantics { contentDescription = "自适应" },
                contentAlignment = Alignment.Center) { thumb() }
        } else {
            val sliderState = rememberSliderState(trackRange = 0f..100f)
            sliderState.value = 100f - strength
            Slider(
                state = sliderState,
                onValueChange = { onValueChange(100f - it) },
                onValueChangeFinished = onValueChangeFinished,
                enabled = enabled,
                interactionSource = interaction,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(48.dp)
                    .semantics {
                        contentDescription = "自适应音频"
                        stateDescription = "已启用，允许的环境噪声 ${strength.roundToInt()}%"
                    },
                thumb = { thumb() },
                track = { Spacer(Modifier.fillMaxWidth().height(1.dp)) },
            )
        }
    }
}

private fun DrawScope.drawNoiseAmountIcon(color: Color, dotted: Boolean, center: Offset) {
    val radius = 8.dp.toPx()
    if (dotted) {
        repeat(12) { index ->
            val angle = index * Math.PI * 2 / 12
            drawCircle(color, radius = 0.9.dp.toPx(),
                center = center + Offset(cos(angle).toFloat() * radius, sin(angle).toFloat() * radius))
        }
    } else drawCircle(color, radius = radius, center = center, style = Stroke(1.5.dp.toPx()))
}
