/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import android.content.Context
import android.content.Intent
import androidx.core.net.toUri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import io.github.n0rthisle.applepods.presentation.navigation.primaryBarClearance
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.n0rthisle.applepods.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.presentation.components.AboutCard
import io.github.n0rthisle.applepods.presentation.components.BatteryView
import io.github.n0rthisle.applepods.presentation.components.LocalPagePadding
import io.github.n0rthisle.applepods.presentation.components.NoiseControlSettings
import io.github.n0rthisle.applepods.presentation.components.PressAndHoldSettings
import io.github.n0rthisle.applepods.presentation.components.SpatialAudioSettings
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import io.github.n0rthisle.applepods.presentation.components.StyledToggle
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.presentation.viewmodel.AppSettingsViewModel
import io.github.n0rthisle.applepods.presentation.viewmodel.SpatialAudioControlState
import io.github.n0rthisle.applepods.presentation.viewmodel.toSpatialAudioControlState
import io.github.n0rthisle.applepods.presentation.viewmodel.EarbudsHomeActions
import io.github.n0rthisle.applepods.presentation.viewmodel.EarbudsHomeNavigation
import io.github.n0rthisle.applepods.presentation.viewmodel.EarbudsHomeState
import io.github.n0rthisle.applepods.presentation.viewmodel.toEarbudsHomeState
import io.github.n0rthisle.applepods.utils.SpatialAudioMode
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun AirPodsSettingsRoute(
    viewModel: AirPodsViewModel,
    appSettingsViewModel: AppSettingsViewModel,
    navigateToRename: () -> Unit,
    navigateToHearingProtection: () -> Unit,
    navigateToHearingAid: () -> Unit,
    navigateToLeftLongPress: () -> Unit,
    navigateToRightLongPress: () -> Unit,
    navigateToEqualizer: () -> Unit,
    navigateToHeadTracking: () -> Unit,
    navigateToAccessibility: () -> Unit,
    navigateToVersion: () -> Unit,
    navigateToCallControlScreen: (String) -> Unit,
    navigateToMicrophoneSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsState()
    val settings = appSettingsViewModel.uiState.collectAsState()
    val spatialAudioState by remember(settings) {
        derivedStateOf { settings.value.toSpatialAudioControlState() }
    }
    val context = LocalContext.current
    val savedImageModelNumber = if (state.instance == null) {
        remember(context, state.connectionGeneration) {
            context.getSharedPreferences("settings", Context.MODE_PRIVATE)
                .getString("airpods_model_number", null)
        }
    } else null
    val homeState = remember(state, savedImageModelNumber) {
        state.toEarbudsHomeState(savedImageModelNumber)
    }
    val actions = remember(viewModel, context) {
        EarbudsHomeActions(
            setNoiseMode = viewModel::setNoiseControlMode,
            setAdaptiveStrength = viewModel.secondaryFeatures::setAdaptiveStrength,
            setPersonalizedVolume = viewModel::setPersonalizedVolumeEnabled,
            setConversationAwareness = viewModel::setConversationAwarenessEnabled,
            setSleepDetection = viewModel::setSleepDetectionEnabled,
            setOptimizedCharging = viewModel::setDynamicEndOfCharge,
            setOffListeningMode = viewModel::setOffListeningMode,
            setAutomaticEarDetection = viewModel::setAutomaticEarDetectionEnabled,
            setAutomaticConnection = viewModel::setAutomaticConnectionEnabled,
            setHeartRateMonitoring = viewModel::setHeartRateMonitoringEnabled,
            reconnect = viewModel::reconnectFromSavedMac,
            disconnect = viewModel::disconnect,
            openBluetoothSettings = { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) },
            openAppPermissions = {
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    "package:${context.packageName}".toUri()))
            },
        )
    }
    val navigation = remember(
        navigateToRename, navigateToHearingProtection, navigateToHearingAid,
        navigateToLeftLongPress, navigateToRightLongPress, navigateToEqualizer,
        navigateToHeadTracking, navigateToAccessibility, navigateToVersion,
        navigateToCallControlScreen, navigateToMicrophoneSettings,
    ) {
        EarbudsHomeNavigation(
            rename = navigateToRename, hearingProtection = navigateToHearingProtection,
            hearingAid = navigateToHearingAid, leftLongPress = navigateToLeftLongPress,
            rightLongPress = navigateToRightLongPress,
            equalizer = navigateToEqualizer, headTracking = navigateToHeadTracking,
            accessibility = navigateToAccessibility, version = navigateToVersion,
            callControl = navigateToCallControlScreen,
            microphone = navigateToMicrophoneSettings,
        )
    }
    AirPodsSettingsScreen(
        state = homeState, actions = actions,
        spatialAudioState = spatialAudioState,
        onSpatialAudioModeChanged = appSettingsViewModel::setSpatialAudioMode,
        navigation = navigation,
    )
}

@Composable
fun AirPodsSettingsScreen(
    state: EarbudsHomeState,
    actions: EarbudsHomeActions = EarbudsHomeActions(),
    navigation: EarbudsHomeNavigation = EarbudsHomeNavigation(),
    topPadding: Dp = 12.dp,
    bottomPadding: Dp = primaryBarClearance(),
    spatialAudioState: SpatialAudioControlState = SpatialAudioControlState(),
    onSpatialAudioModeChanged: (SpatialAudioMode) -> Unit = {},
) {
    val capabilities = state.capabilities
    val muteAction = stringResource(R.string.mute_unmute)
    val hangupAction = stringResource(R.string.hang_up)
    val extraPadding = remember(topPadding, bottomPadding) {
        PaddingValues(start = 16.dp, end = 16.dp, top = topPadding, bottom = bottomPadding)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface),
        contentPadding = LocalPagePadding.current + extraPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "device", contentType = "device") {
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                cornerRadius = 24.dp,
                insideMargin = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
            ) {
                Text(state.name, style = MiuixTheme.textStyles.title2)
                Text(state.modelName.ifBlank { "连接后识别耳机型号" },
                    style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(top = 4.dp))
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Box(Modifier.size(6.dp).background(
                        if (state.connected) MiuixTheme.colorScheme.primary else MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        CircleShape))
                    Text(
                        when {
                            !state.hasBluetoothPermission -> "需要附近设备权限"
                            state.connected && !state.controlsReady -> "应用已连接，正在同步设置"
                            state.connected -> "应用已连接"
                            state.requestingConnection -> "正在请求连接"
                            else -> "应用未连接"
                        },
                        style = MiuixTheme.textStyles.footnote1,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    )
                }
                Spacer(Modifier.height(16.dp))
                BatteryView(state.battery, state.budsImage, state.caseImage,
                    leftRes = state.leftImage, rightRes = state.rightImage, overEar = state.overEar)
            }
        }
        if (!state.hasBluetoothPermission) {
            item(key = "permissions", contentType = "status") {
                StatusCard("允许访问附近设备", "授权后才能读取耳机连接和电量，并使用耳机控制。") {
                    TextButton("前往授权", actions.openAppPermissions, Modifier.fillMaxWidth(), minHeight = 48.dp)
                }
            }
        } else if (!state.connected) {
            item(key = "connection", contentType = "status") {
                StatusCard(
                    if (state.requestingConnection) "正在请求连接耳机" else "连接你的 AirPods",
                    state.connectionFeedback ?: if (state.hasSavedDevice) {
                        val prompt = if (state.overEar) "请佩戴耳机。" else "请打开充电盒或佩戴耳机。"
                        "${prompt}应用连接用于同步电量与设置，音频连接由系统蓝牙管理。"
                    } else {
                        "请先在系统蓝牙设置中配对 AirPods，再返回应用连接。"
                    },
                ) {
                    if (state.hasSavedDevice) {
                        TextButton(
                            if (state.requestingConnection) "正在请求连接…" else "连接上次的耳机",
                            actions.reconnect, Modifier.fillMaxWidth(), enabled = !state.requestingConnection,
                            minHeight = 48.dp,
                        )
                        Spacer(Modifier.height(8.dp))
                    }
                    TextButton("打开蓝牙设置", actions.openBluetoothSettings,
                        Modifier.fillMaxWidth(), minHeight = 48.dp)
                }
            }
        } else {
            if (!state.controlsReady) {
                item(key = "waiting", contentType = "item") {
                    StyledListItem(
                        name = "正在读取耳机设置",
                        description = "耳机已建立应用连接。功能控制会在型号和设置返回后显示，请保持耳机处于可连接状态。",
                        onClick = null,
                    )
                }
            }
            if (state.controlsReady) {
                if (Capability.LISTENING_MODE in capabilities) {
                    item(key = "noise", contentType = "noise") {
                        NoiseControlSettings(state.showOffMode, state.noiseMode, actions.setNoiseMode,
                            supportsAdaptive = Capability.ADAPTIVE_AUDIO in capabilities,
                            enabled = state.connected,
                            adaptiveStrength = state.adaptiveStrength,
                            onAdaptiveStrengthChanged = actions.setAdaptiveStrength)
                    }
                }
                if (spatialAudioState.visible) {
                    item(key = "spatial_audio", contentType = "spatial") {
                        SpatialAudioSettings(spatialAudioState, onSpatialAudioModeChanged)
                    }
                }
                item(key = "name", contentType = "item") {
                    StyledListItem(name = "耳机名称", description = state.name, onClick = navigation.rename)
                }
                if (Capability.HRM in capabilities) {
                    item(key = "heart", contentType = "list") {
                        StyledList(title = "心率") {
                            StyledToggle(label = "心率监测", checked = state.heartRateEnabled,
                                onCheckedChange = actions.setHeartRateMonitoring)
                            StyledListItem(name = "当前心率", description = when {
                                !state.heartRateEnabled -> "未开启"
                                state.heartRateBpm != null -> "${state.heartRateBpm} 次/分钟"
                                else -> "等待有效心率数据"
                            })
                        }
                    }
                }
                val hasAudioSettings =
                    Capability.ADAPTIVE_VOLUME in capabilities || Capability.CONVERSATION_AWARENESS in capabilities
                if (hasAudioSettings) {
                    item(key = "audio", contentType = "list") {
                        StyledList(title = "聆听体验") {
                            if (Capability.ADAPTIVE_VOLUME in capabilities) {
                                if (state.personalizedVolume != null) {
                                    StyledToggle(label = "个性化音量", description = "根据周围环境调整媒体音量。",
                                        checked = state.personalizedVolume, onCheckedChange = actions.setPersonalizedVolume)
                                } else StyledListItem(name = "个性化音量", description = "等待耳机返回状态")
                            }
                            if (Capability.CONVERSATION_AWARENESS in capabilities) {
                                if (state.conversationAwareness != null) {
                                    StyledToggle(label = "对话感知", description = "说话时降低媒体音量，便于听清对话。",
                                        checked = state.conversationAwareness, onCheckedChange = actions.setConversationAwareness)
                                } else StyledListItem(name = "对话感知", description = "等待耳机返回状态")
                            }
                            StyledListItem(name = "均衡器", onClick = navigation.equalizer)
                        }
                    }
                }
                if (!hasAudioSettings) {
                    item(key = "equalizer", contentType = "item") {
                        StyledListItem(title = "聆听体验", name = "均衡器", onClick = navigation.equalizer)
                    }
                }
                val showHearingProtection = Capability.PPE in capabilities ||
                    (Capability.LOUD_SOUND_REDUCTION in capabilities && state.vendorBridgeAvailable)
                if (showHearingProtection || Capability.HEARING_AID in capabilities) {
                    item(key = "hearing", contentType = "list") {
                        StyledList(title = "听力健康") {
                            if (showHearingProtection) {
                                StyledListItem(name = "听力保护", onClick = navigation.hearingProtection)
                            }
                            if (Capability.HEARING_AID in capabilities) {
                                StyledListItem(name = "助听器",
                                    description = if (state.vendorBridgeAvailable) null else "需要启用系统桥接",
                                    enabled = state.vendorBridgeAvailable,
                                    onClick = if (state.vendorBridgeAvailable) navigation.hearingAid else null)
                            }
                        }
                    }
                }
                if (Capability.STEM_CONFIG in capabilities) {
                    item(key = "press", contentType = "list") {
                        PressAndHoldSettings(state.leftAction, state.rightAction,
                            navigation.leftLongPress, navigation.rightLongPress)
                    }
                }
                if (Capability.STEM_CONFIG in capabilities || state.callControlsFlipped != null) {
                    item(key = "calls", contentType = "list") {
                        StyledList(title = "通话控制") {
                        StyledListItem(name = "接听电话", description = "按一下")
                        StyledListItem(name = "静音或取消静音",
                            description = state.callControlsFlipped?.let { if (it) "按两下" else "按一下" } ?: "等待耳机返回状态",
                            enabled = state.callControlsFlipped != null,
                            onClick = if (state.callControlsFlipped != null) ({ navigation.callControl(muteAction) }) else null)
                        StyledListItem(name = "挂断电话",
                            description = state.callControlsFlipped?.let { if (it) "按一下" else "按两下" } ?: "等待耳机返回状态",
                            enabled = state.callControlsFlipped != null,
                            onClick = if (state.callControlsFlipped != null) ({ navigation.callControl(hangupAction) }) else null)
                        }
                    }
                }
                if (!state.overEar) item(key = "microphone", contentType = "item") {
                    StyledListItem(name = "麦克风", description = state.microphone ?: "选择麦克风",
                        onClick = navigation.microphone)
                }
                item(key = "connection_settings", contentType = "list") {
                    StyledList(title = "连接与佩戴") {
                        StyledToggle(label = if (state.overEar) "自动头部检测" else "自动入耳检测", checked = state.automaticEarDetection,
                            onCheckedChange = actions.setAutomaticEarDetection)
                        StyledToggle(label = "自动连接", checked = state.automaticConnection,
                            onCheckedChange = actions.setAutomaticConnection)
                        if (Capability.SLEEP_DETECTION in capabilities) {
                            if (state.sleepDetection != null) {
                                StyledToggle(label = "睡眠检测", checked = state.sleepDetection,
                                    onCheckedChange = actions.setSleepDetection)
                            } else StyledListItem(name = "睡眠检测", description = "等待耳机返回状态")
                        }
                        if (Capability.HEAD_GESTURES in capabilities) {
                            StyledListItem(name = "头部手势", description = if (state.headGesturesEnabled) "已开启" else "已关闭",
                                onClick = navigation.headTracking)
                        }
                        if (state.optimizedCharging != null) {
                            StyledToggle(label = "优化充电上限", checked = state.optimizedCharging,
                                onCheckedChange = actions.setOptimizedCharging)
                        } else if (!state.overEar) StyledListItem(name = "优化充电上限", description = "耳机尚未提供此状态")
                        StyledListItem(name = "辅助功能", onClick = navigation.accessibility)
                        if (Capability.LOUD_SOUND_REDUCTION in capabilities) {
                            StyledToggle(label = "允许关闭聆听模式", checked = state.showOffMode,
                                onCheckedChange = actions.setOffListeningMode)
                        }
                    }
                }
            }
            if (!state.controlsReady) {
                item(key = "name", contentType = "item") {
                    StyledListItem(name = "耳机名称", description = state.name, onClick = navigation.rename)
                }
            }
            item(key = "about", contentType = "list") {
                AboutCard(state.modelName.ifBlank { "—" }, state.modelNumber.ifBlank { "—" },
                    state.serialNumbers, state.firmware.ifBlank { "—" }, navigation.version)
            }
            item(key = "disconnect", contentType = "button") {
                TextButton("断开应用连接", actions.disconnect, Modifier.fillMaxWidth(), minHeight = 48.dp)
            }
        }
    }
}

@Composable
private fun StatusCard(title: String, summary: String, actions: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp)) {
        Text(title, style = MiuixTheme.textStyles.headline1)
        Text(summary, style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(top = 8.dp, bottom = 12.dp))
        actions()
    }
}
