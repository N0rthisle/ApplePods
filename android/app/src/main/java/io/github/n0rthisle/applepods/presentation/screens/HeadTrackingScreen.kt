/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.presentation.components.StyledToggle
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.abs
@Composable
fun HeadTrackingScreen(viewModel: AirPodsViewModel) {
    val state by viewModel.uiState.collectAsState()
    val acceleration by viewModel.acceleration.collectAsState()
    val scope = rememberCoroutineScope()
    var feedback by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    val points = remember { mutableStateListOf<Pair<Float, Float>>() }
    DisposableEffect(state.isLocallyConnected) {
        if (state.isLocallyConnected) viewModel.startHeadTracking()
        onDispose { viewModel.stopHeadTracking() }
    }
    LaunchedEffect(acceleration, state.headTrackingActive) {
        if (state.isLocallyConnected && state.headTrackingActive) {
            points.add(acceleration.horizontal to acceleration.vertical)
            if (points.size > 100) points.removeAt(0)
        }
    }
    Column(Modifier.fillMaxSize().secondaryPageScroll().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        StyledToggle(label = "头部手势", description = "通过点头或摇头响应支持的通话操作。", checked = state.headGesturesEnabled,
            onCheckedChange = viewModel::setHeadGesturesEnabled, enabled = state.isLocallyConnected)
        Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(16.dp)) {
            Text("转动速度", style = MiuixTheme.textStyles.headline1)
            Text(if (state.isLocallyConnected) "横向 / 纵向" else "连接耳机后可查看实时数据", style = MiuixTheme.textStyles.body2,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
            val horizontal = MiuixTheme.colorScheme.primary
            val vertical = MiuixTheme.colorScheme.error
            val grid = MiuixTheme.colorScheme.dividerLine
            Canvas(Modifier.fillMaxWidth().height(220.dp).padding(top = 16.dp)) {
                val scale = (points.maxOfOrNull { maxOf(abs(it.first), abs(it.second)) } ?: 1000f).coerceAtLeast(1000f)*1.2f
                listOf(0.25f,0.5f,0.75f).forEach { y -> drawLine(grid, Offset(0f,size.height*y),Offset(size.width,size.height*y)) }
                points.zipWithNext().forEachIndexed { i, (a,b) ->
                    val x = size.width/99
                    drawLine(horizontal, Offset(i*x,size.height/2-a.first/scale*size.height/2),Offset((i+1)*x,size.height/2-b.first/scale*size.height/2),2.dp.toPx())
                    drawLine(vertical, Offset(i*x,size.height/2-a.second/scale*size.height/2),Offset((i+1)*x,size.height/2-b.second/scale*size.height/2),2.dp.toPx())
                }
            }
        }
        TextButton(if (testing) "等待头部手势…" else "测试头部手势", onClick = {
            testing=true; feedback="请点头或摇头。"
            scope.launch {
                val result = withTimeoutOrNull(12000) { viewModel.testHeadGestures() }
                feedback = when(result) { true -> "已检测到点头"; false -> "已检测到摇头"; null -> "未获得有效手势，请检查耳机连接后重试。" }
                testing=false
            }
        }, enabled = state.isLocallyConnected && !testing, modifier = Modifier.fillMaxWidth())
        if (feedback.isNotBlank()) Text(feedback, style = MiuixTheme.textStyles.body2)
    }
}
