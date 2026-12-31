/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.github.n0rthisle.applepods.presentation.screens

import android.content.Intent
import io.github.n0rthisle.applepods.utils.RootAccess
import io.github.n0rthisle.applepods.utils.RootAccessState
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.plus
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.components.LocalPagePadding
import io.github.n0rthisle.applepods.presentation.navigation.primaryBarClearance
import io.github.n0rthisle.applepods.presentation.components.ScopeRestartDialog
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import io.github.n0rthisle.applepods.presentation.components.StyledSlider
import io.github.n0rthisle.applepods.presentation.components.StyledToggle
import io.github.n0rthisle.applepods.presentation.viewmodel.AppSettingsViewModel
import io.github.n0rthisle.applepods.presentation.viewmodel.ScopeRestartViewModel
import io.github.n0rthisle.applepods.utils.XposedServiceHolder
import io.github.n0rthisle.applepods.utils.XposedState
import io.github.n0rthisle.applepods.xiaomifix.NativePopupPreview
import io.github.n0rthisle.applepods.presentation.components.GlassAction
import io.github.n0rthisle.applepods.presentation.components.LocalPageBackdrop
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val THEME_MODE_VALUES = listOf("system", "light", "dark")
private val THEME_MODE_LABELS = listOf("跟随系统", "浅色", "深色")
private val CA_VOLUME_SNAP_POINTS = listOf(44f)

@Composable
fun AppSettingsScreen(
    viewModel: AppSettingsViewModel = viewModel(),
    scopeRestartViewModel: ScopeRestartViewModel = viewModel(),
    navigateToTroubleshooting: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val state by viewModel.uiState.collectAsState()
    val restartState by scopeRestartViewModel.scopeRestartState.collectAsState()
    val xposedService by XposedServiceHolder.serviceState.collectAsState()
    val rootAccess by RootAccessState.status.collectAsState()
    val lifecycleOwner = LocalLifecycleOwner.current
    val hasNotificationAccess = remember { mutableStateOf(false) }
    val showNativePopupPreview = remember { mutableStateOf(false) }

    fun refreshNotificationAccess() {
        scope.launch {
            hasNotificationAccess.value = withContext(Dispatchers.IO) {
                NotificationManagerCompat
                    .getEnabledListenerPackages(context)
                    .contains(context.packageName)
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        refreshNotificationAccess()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshNotificationAccess()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val openNotificationAccessSettings: () -> Unit = remember(context) {
        {
            runCatching {
                context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            }.onFailure {
                context.startActivity(Intent(Settings.ACTION_SETTINGS))
            }
        }
    }
    val bottomClearance = primaryBarClearance()
    val extraPadding = remember(bottomClearance) {
        PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = bottomClearance)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MiuixTheme.colorScheme.surface),
        contentPadding = LocalPagePadding.current + extraPadding,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item(key = "appearance", contentType = "list") {
            StyledList(title = stringResource(R.string.appearance)) {
                item {
                    GlassDropdownPreference(
                        backdrop = LocalPageBackdrop.current,
                        title = "显示模式",
                        items = THEME_MODE_LABELS,
                        selectedIndex = THEME_MODE_VALUES.indexOf(state.themeMode).coerceAtLeast(0),
                        onSelectedIndexChange = { viewModel.setThemeMode(THEME_MODE_VALUES[it]) },
                    )
                }
            }
        }

        item(key = "spatial_audio", contentType = "toggle") {
            StyledToggle(
                title = stringResource(R.string.audio_settings),
                label = stringResource(R.string.spatial_audio),
                description = when {
                    state.spatialAudioEnabling -> "正在检查并开启空间音频…"
                    state.spatialAudioError != null -> state.spatialAudioError
                    !state.spatialAudioEnabled -> stringResource(R.string.spatial_audio_settings_description)
                    !state.spatialAudioCapabilityChecked -> "请重新开启以检查系统支持"
                    !state.spatializerAvailable -> "当前系统不支持空间音频"
                    else -> stringResource(R.string.spatial_audio_settings_enabled_description)
                },
                checked = state.spatialAudioEnabled,
                enabled = !state.spatialAudioEnabling,
                onCheckedChange = viewModel::setSpatialAudioEnabled,
            )
        }

        item(key = "background", contentType = "toggle") {
            StyledToggle(
                title = stringResource(R.string.background),
                label = stringResource(R.string.hide_from_recents),
                checked = state.hideFromRecents,
                onCheckedChange = viewModel::setHideFromRecents
            )
        }

        item(key = "connection_prompts", contentType = "list") {
            StyledList(title = stringResource(R.string.connection_prompts)) {
                StyledToggle(
                    label = stringResource(R.string.connection_island),
                    description = stringResource(R.string.connection_island_description),
                    checked = state.connectionIslandEnabled,
                    onCheckedChange = viewModel::setConnectionIslandEnabled,
                )
                StyledToggle(
                    label = stringResource(R.string.connection_notification),
                    description = stringResource(R.string.connection_notification_description),
                    checked = state.connectionNotificationEnabled,
                    onCheckedChange = viewModel::setConnectionNotificationEnabled,
                )

                if (state.connectionSuccessful) {
                    StyledToggle(
                        label = stringResource(R.string.native_connection_popups),
                        description = stringResource(R.string.native_connection_popups_description),
                        checked = state.nativeConnectionPopups,
                        enabled = xposedService != null,
                        onCheckedChange = viewModel::setNativeConnectionPopups,
                    )
                    StyledListItem(
                        name = stringResource(R.string.native_popup_preview),
                        description = stringResource(R.string.native_popup_preview_description),
                        enabled = xposedService != null && state.nativeConnectionPopups,
                        onClick = { showNativePopupPreview.value = true },
                    )
                }
            }
        }

        item(key = "notification_announcements", contentType = "list") {
            StyledList(
                title = stringResource(R.string.notification_announcements),
                description = stringResource(R.string.notification_announcements_description)
            ) {
                StyledToggle(
                    label = stringResource(R.string.announce_notifications_on_lock_screen),
                    description = stringResource(R.string.announce_notifications_on_lock_screen_description),
                    checked = state.notificationAnnouncementsEnabled,
                    onCheckedChange = { enabled ->
                        viewModel.setNotificationAnnouncementsEnabled(enabled)
                        if (enabled && !hasNotificationAccess.value) {
                            openNotificationAccessSettings()
                        }
                    }
                )
                StyledListItem(
                    name = stringResource(R.string.notification_access),
                    description = stringResource(
                        if (hasNotificationAccess.value) {
                            R.string.notification_access_granted
                        } else {
                            R.string.notification_access_required
                        }
                    ),
                    onClick = openNotificationAccessSettings
                )
                StyledListItem(
                    name = stringResource(R.string.voice_engine),
                    description = stringResource(
                        if (state.xiaomiTtsAvailable) {
                            R.string.xiaoai_voice_engine_active
                        } else {
                            R.string.default_voice_engine_fallback
                        }
                    ),
                    enabled = false
                )
            }
        }

        if (state.connectionSuccessful) {
            item(key = "conversational_awareness", contentType = "list") {
                StyledList(title = stringResource(R.string.conversational_awareness)) {
                    StyledToggle(
                        label = stringResource(R.string.conversational_awareness_pause_music),
                        description = stringResource(R.string.conversational_awareness_pause_music_description),
                        checked = state.conversationalAwarenessPauseMusicEnabled,
                        onCheckedChange = viewModel::setConversationalAwarenessPauseMusicEnabled,
                    )

                    StyledToggle(
                        label = stringResource(R.string.relative_conversational_awareness_volume),
                        description = stringResource(R.string.relative_conversational_awareness_volume_description),
                        checked = state.relativeConversationalAwarenessVolumeEnabled,
                        onCheckedChange = viewModel::setRelativeConversationalAwarenessVolumeEnabled,
                    )
                }
            }

            item(key = "conversational_awareness_volume", contentType = "slider") {
                val conversationalAwarenessVolume = state.conversationalAwarenessVolume
                StyledSlider(
                    label = stringResource(R.string.conversational_awareness_volume),
                    valueLabel = "${conversationalAwarenessVolume.roundToInt()}%",
                    value = conversationalAwarenessVolume,
                    valueRange = 10f..85f,
                    snapPoints = CA_VOLUME_SNAP_POINTS,
                    startLabel = "10%",
                    endLabel = "85%",
                    onValueChange = viewModel::setConversationalAwarenessVolume,
                    independent = true,
                )
            }

            if (rootAccess == RootAccess.GRANTED) {
                item(key = "ear_detection", contentType = "toggle") {
                    StyledToggle(
                        title = stringResource(R.string.ear_detection),
                        label = stringResource(R.string.disconnect_when_not_wearing),
                        description = stringResource(R.string.disconnect_when_not_wearing_description),
                        checked = state.disconnectWhenNotWearing,
                        onCheckedChange = viewModel::setDisconnectWhenNotWearing,
                    )
                }
            }

            item(key = "takeover_airpods_state", contentType = "list") {
                StyledList(title = stringResource(R.string.takeover_airpods_state)) {
                    StyledToggle(
                        label = stringResource(R.string.takeover_disconnected),
                        description = stringResource(R.string.takeover_disconnected_desc),
                        checked = state.takeoverWhenDisconnected,
                        onCheckedChange = viewModel::setTakeoverWhenDisconnected,
                    )
                    StyledToggle(
                        label = stringResource(R.string.takeover_idle),
                        description = stringResource(R.string.takeover_idle_desc),
                        checked = state.takeoverWhenIdle,
                        onCheckedChange = viewModel::setTakeoverWhenIdle,
                    )
                    StyledToggle(
                        label = stringResource(R.string.takeover_music),
                        description = stringResource(R.string.takeover_music_desc),
                        checked = state.takeoverWhenMusic,
                        onCheckedChange = viewModel::setTakeoverWhenMusic,
                    )

                    StyledToggle(
                        label = stringResource(R.string.takeover_call),
                        description = stringResource(R.string.takeover_call_desc),
                        checked = state.takeoverWhenCall,
                        onCheckedChange = viewModel::setTakeoverWhenCall,
                    )
                }
            }

            item(key = "takeover_phone_state", contentType = "list") {
                StyledList(title = stringResource(R.string.takeover_phone_state)) {
                    StyledToggle(
                        label = stringResource(R.string.takeover_ringing_call),
                        checked = state.takeoverWhenRingingCall,
                        onCheckedChange = viewModel::setTakeoverWhenRingingCall,
                    )
                    StyledToggle(
                        label = stringResource(R.string.takeover_media_start),
                        checked = state.takeoverWhenMediaStart,
                        onCheckedChange = viewModel::setTakeoverWhenMediaStart,
                    )
                }
            }
        } else {
            item(key = "customizations_unavailable", contentType = "notice") {
                Box(
                    modifier = Modifier
                        .background(MiuixTheme.colorScheme.surface)
                        .padding(horizontal = 16.dp)
                        .padding(top = 16.dp, bottom = 2.dp)
                ) {
                    Text(
                        text = stringResource(R.string.customizations_unavailable),
                        style = MiuixTheme.textStyles.body1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
            }
        }

        item(key = "advanced_options", contentType = "list") {
            val emulationRequirement = when {
                xposedService == null -> R.string.requires_xposed
                !XposedState.bluetoothScopeEnabled -> R.string.requires_bluetooth_scope
                else -> null
            }
            StyledList(title = stringResource(R.string.advanced_options)) {
                if (state.connectionSuccessful) {
                    StyledToggle(
                        label = stringResource(R.string.use_alternate_head_tracking_packets),
                        description = stringResource(R.string.use_alternate_head_tracking_packets_description),
                        checked = state.useAlternateHeadTrackingPackets,
                        onCheckedChange = viewModel::setUseAlternateHeadTrackingPackets,
                    )
                }
                StyledToggle(
                    label = stringResource(R.string.act_as_an_apple_device),
                    description = stringResource(emulationRequirement ?: R.string.act_as_an_apple_device_description),
                    enabled = emulationRequirement == null,
                    checked = state.vendorIdHook,
                    onCheckedChange = { enabled ->
                        Toast.makeText(context, R.string.restart_bluetooth_scope, Toast.LENGTH_SHORT).show()
                        viewModel.setVendorIdHook(enabled)
                    },
                )
            }
        }

        item(key = "troubleshooting", contentType = "list") {
            TroubleshootingActions(
                navigateToTroubleshooting = navigateToTroubleshooting,
                onRestartScopes = scopeRestartViewModel::showScopeRestartDialog,
            )
        }
    }

    ScopeRestartDialog(
        state = restartState,
        onSelected = scopeRestartViewModel::setScopeSelected,
        onConfirm = scopeRestartViewModel::confirmScopeRestart,
        onDismiss = scopeRestartViewModel::dismissScopeRestartDialog,
    )

    GlassDialog(
        backdrop = LocalPageBackdrop.current,
        show = showNativePopupPreview.value,
        title = stringResource(R.string.native_popup_preview),
        onDismissRequest = { showNativePopupPreview.value = false },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassAction(
                stringResource(R.string.native_popup_preview_island),
                modifier = Modifier.weight(1f),
                onClick = {
                    showNativePopupPreview.value = false
                    NativePopupPreview.request(context, NativePopupPreview.Surface.ISLAND)
                },
            )
            GlassAction(
                stringResource(R.string.native_popup_preview_bottom),
                modifier = Modifier.weight(1f),
                onClick = {
                    showNativePopupPreview.value = false
                    NativePopupPreview.request(context, NativePopupPreview.Surface.BOTTOM)
                },
            )
        }
    }
}

@Composable
internal fun TroubleshootingActions(
    navigateToTroubleshooting: () -> Unit,
    onRestartScopes: () -> Unit,
) {
    StyledList {
        StyledListItem(
            name = stringResource(R.string.troubleshooting),
            onClick = navigateToTroubleshooting,
        )
        StyledListItem(
            name = stringResource(R.string.restart_scopes),
            onClick = onRestartScopes,
        )
    }
}
