/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsUiState
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.utils.RootAccess
import io.github.n0rthisle.applepods.utils.RootAccessState
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun EqualizerPlaybackEffect(viewModel: AirPodsViewModel, player: EqualizerPlayback) {
    val state by viewModel.uiState.collectAsState()
    if (!state.customEq.isEnabled()) return
    val root by RootAccessState.status.collectAsState()
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(player, root) {
        player.start()
        val job = if (root == RootAccess.GRANTED) scope.launch { player.observeSpectrum() } else null
        onPauseOrDispose {
            job?.cancel()
            player.stop()
        }
    }
}

@Composable
internal fun EqualizerRoute(viewModel: AirPodsViewModel, playback: EqualizerPlayback? = null) {
    val context = LocalContext.current
    val player = playback ?: remember(context) { EqualizerPlayback(context) }
    if (playback == null) EqualizerPlaybackEffect(viewModel, player)
    val state by viewModel.uiState.collectAsState()
    EqualizerScreen(state, player, setCustomEqEnabled = viewModel::setCustomEqEnabled, setCustomEq = viewModel::setCustomEq)
}

@Composable
private fun EqualizerScreen(
    state: AirPodsUiState,
    player: EqualizerPlayback,
    topPadding: Dp = 12.dp,
    bottomPadding: Dp = 24.dp,
    setCustomEqEnabled: (Boolean) -> Unit,
    setCustomEq: (Int, Int, Int) -> Unit,
) {
    val eq = state.customEq
    val canEdit = state.isLocallyConnected && state.initialControlsReady
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    val background = if (dark) Color(0xFF1C1C1E) else Color.White
    val divider = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.14f)
    val card = Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(background)
    Column(
        Modifier.fillMaxSize().secondaryPageScroll().padding(horizontal = 16.dp)
            .padding(top = topPadding, bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        Column(card) {
            ModeRow("推荐", !eq.isEnabled(), canEdit) { setCustomEqEnabled(false) }
            Spacer(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(0.5.dp).background(divider))
            ModeRow("自定义", eq.isEnabled(), canEdit) { setCustomEqEnabled(true) }
        }
        if (eq.isEnabled()) {
            Column(card.padding(16.dp)) {
                PlaybackRow(player)
                Spacer(Modifier.height(24.dp))
                key(state.connectionGeneration, state.controlDeviceAddress) {
                    EqualizerGraph(eq, canEdit, player.spectrum, background, setCustomEq)
                }
            }
        }
    }
}

private val playbackBlue = Color(0xFF0A8EFF)

@Composable
private fun ModeRow(label: String, checked: Boolean, enabled: Boolean, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 54.dp)
        .semantics { selected = checked }
        .clickable(enabled = enabled, role = Role.RadioButton, onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = MiuixTheme.colorScheme.onSurface.copy(alpha = if (enabled) 1f else 0.45f))
        if (checked) Icon(Icons.Default.Check, null, Modifier.size(21.dp), tint = playbackBlue)
    }
}

@Composable
private fun PlaybackRow(player: EqualizerPlayback) {
    val context = LocalContext.current
    val colors = MiuixTheme.colorScheme
    val track = player.track
    val art = track.artwork
    val active = player.playing || track.title.isNotBlank()
    val tint = if (active) playbackBlue else colors.onSurfaceVariantSummary
    val placeholder = colors.onSurface.copy(alpha = 0.07f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val artwork = Modifier.size(58.dp).clip(RoundedCornerShape(9.dp)).background(placeholder)
        Box(if (player.hasAccess || track.title.isNotBlank() || art != null) artwork else artwork.clickable(
            role = Role.Button, onClickLabel = "开启通知使用权以显示曲目",
        ) {
            try {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                context.startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }) {
            if (art != null && !art.isRecycled) {
                Image(art.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (track.title.isNotBlank()) {
                Text(track.title, style = MiuixTheme.textStyles.body1, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (track.artist.isNotBlank()) {
                Text(track.artist, style = MiuixTheme.textStyles.body2, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariantSummary)
            }
        }
        Box(Modifier.size(48.dp).clip(CircleShape).background(if (active) tint.copy(alpha = 0.12f) else placeholder)
            .clickable(role = Role.Button, onClick = player::toggle)
            .semantics { contentDescription = if (player.playing) "暂停" else "播放" },
            contentAlignment = Alignment.Center) {
            if (player.playing) {
                Canvas(Modifier.size(18.dp)) {
                    for (left in listOf(0.1f, 0.6f)) {
                        drawRoundRect(tint, Offset(size.width * left, 0f),
                            Size(size.width * 0.3f, size.height), CornerRadius(1.5.dp.toPx()))
                    }
                }
            } else Icon(Icons.Default.PlayArrow, null, Modifier.size(28.dp), tint = tint)
        }
    }
}
