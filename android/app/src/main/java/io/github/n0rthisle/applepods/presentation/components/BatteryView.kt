/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.components

import androidx.compose.animation.core.animateFloatAsState
import top.yukonga.miuix.kmp.anim.folmeSpring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.presentation.viewmodel.displayLevel
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun BatteryView(
    batteryList: List<Battery>,
    budsRes: Int,
    caseRes: Int,
    leftRes: Int = budsRes,
    rightRes: Int = budsRes,
    overEar: Boolean = false,
) {
    val statusLines = if (LocalDensity.current.fontScale > 1.3f) 2 else 1
    if (overEar) {
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            BatterySlot(
                sample = batteryList.firstOrNull { it.component == BatteryComponent.HEADPHONES },
                title = "耳机",
                image = budsRes,
                statusLines = statusLines,
                modifier = Modifier.widthIn(max = 192.dp).fillMaxWidth(),
            )
        }
        return
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BatterySlot(
            sample = batteryList.firstOrNull { it.component == BatteryComponent.LEFT },
            title = "左耳",
            image = leftRes,
            statusLines = statusLines,
            modifier = Modifier.weight(1f),
        )
        BatterySlot(
            sample = batteryList.firstOrNull { it.component == BatteryComponent.RIGHT },
            title = "右耳",
            image = rightRes,
            statusLines = statusLines,
            modifier = Modifier.weight(1f),
        )
        BatterySlot(
            sample = batteryList.firstOrNull { it.component == BatteryComponent.CASE },
            title = "充电盒",
            image = caseRes,
            statusLines = statusLines,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BatterySlot(
    sample: Battery?,
    title: String,
    image: Int,
    statusLines: Int,
    modifier: Modifier = Modifier,
) {
    val level = sample?.displayLevel()
    val status = when {
        level == null -> "等待更新"
        sample.status == BatteryStatus.CHARGING -> "充电中"
        sample.status == BatteryStatus.OPTIMIZED_CHARGING -> "优化充电中"
        else -> ""
    }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            painter = painterResource(image), contentDescription = title,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().aspectRatio(4f / 3f).padding(4.dp),
        )
        Spacer(Modifier.height(12.dp))
        BatteryLevelIndicator(level, sample?.status ?: BatteryStatus.DISCONNECTED, title, status)
        Text(title, style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
        Text(status, style = MiuixTheme.textStyles.footnote2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp),
            minLines = statusLines, maxLines = statusLines)
    }
}

@Composable
private fun BatteryLevelIndicator(level: Int?, status: Int, title: String, statusText: String) {
    val isDarkTheme = MiuixTheme.colorScheme.onSurface.luminance() > 0.5f
    val charging = level != null && (status == BatteryStatus.CHARGING || status == BatteryStatus.OPTIMIZED_CHARGING)
    val optimized = level != null && status == BatteryStatus.OPTIMIZED_CHARGING
    val progressState = animateFloatAsState(
        targetValue = (level ?: 0) / 100f,
        animationSpec = folmeSpring(damping = 1f, response = 0.38f, visibilityThreshold = 0.001f),
        label = "batteryLevel",
    )
    val chargingScaleState = animateFloatAsState(
        targetValue = if (charging) 1f else 0f,
        animationSpec = folmeSpring(damping = 0.86f, response = 0.30f),
        label = "batteryCharging",
    )
    val trackColor = if (isDarkTheme) Color(0xFF272728) else Color(0xFFE3E3E8)
    val fillColor = if ((level ?: 0) > 25) {
        if (isDarkTheme) Color(0xFF2ED158) else Color(0xFF35C759)
    } else {
        if (isDarkTheme) Color(0xFFFC4244) else Color(0xFFFE373C)
    }
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) {
            contentDescription = "${title}电量"
            stateDescription = listOfNotNull(level?.let { "$it%" } ?: "未知", statusText.takeIf { it.isNotBlank() })
                .joinToString("，")
            if (level != null) progressBarRangeInfo = ProgressBarRangeInfo(level / 100f, 0f..1f)
        },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.sizeIn(maxWidth = 34.dp, maxHeight = 34.dp).aspectRatio(1f), contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val strokeWidth = 4.dp.toPx()
                val inset = strokeWidth / 2
                val arcSize = Size(size.width - strokeWidth, size.height - strokeWidth)
                val stroke = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                val limit = if (optimized) 0.8f else 1f
                val progress = progressState.value
                drawArc(
                    color = trackColor, startAngle = -90f, sweepAngle = 360f * limit,
                    useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = stroke,
                )
                if (level != null && progress > 0f) {
                    drawArc(
                        color = fillColor, startAngle = -90f, sweepAngle = 360f * progress.coerceAtMost(limit),
                        useCenter = false, topLeft = Offset(inset, inset), size = arcSize, style = stroke,
                    )
                }
                if (optimized) {
                    val angle = Math.toRadians((-90f + 360f * limit).toDouble())
                    val direction = Offset(cos(angle).toFloat(), sin(angle).toFloat())
                    val radius = (size.minDimension - strokeWidth) / 2
                    drawLine(
                        color = if ((level ?: 0) >= 80) fillColor else trackColor,
                        start = center + direction * radius,
                        end = center + direction * 8.dp.toPx(),
                        strokeWidth = strokeWidth, cap = StrokeCap.Round,
                    )
                }
            }
            if (level != null) {
                Spacer(
                    Modifier
                        .size(width = 12.dp, height = 16.dp)
                        .graphicsLayer {
                            val s = chargingScaleState.value
                            scaleX = s
                            scaleY = s
                        }
                        .drawWithCache {
                            val bolt = Path().apply {
                                moveTo(size.width * 0.63f, 0f)
                                lineTo(0f, size.height * 0.57f)
                                lineTo(size.width * 0.43f, size.height * 0.57f)
                                lineTo(size.width * 0.32f, size.height)
                                lineTo(size.width, size.height * 0.39f)
                                lineTo(size.width * 0.56f, size.height * 0.39f)
                                close()
                            }
                            onDrawBehind { drawPath(bolt, fillColor) }
                        }
                )
            }
        }
        Text(
            text = level?.let { "$it%" } ?: "—",
            style = MiuixTheme.textStyles.footnote1,
            fontSize = 14.sp,
            color = MiuixTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}
