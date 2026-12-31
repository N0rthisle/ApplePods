/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.preview
import android.content.Intent
import android.os.Bundle
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import io.github.n0rthisle.applepods.presentation.navigation.AppNavGraph
import io.github.n0rthisle.applepods.presentation.navigation.Screen
import top.yukonga.miuix.kmp.nav.core.navBackStackOf
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import io.github.n0rthisle.applepods.MainActivity
import io.github.n0rthisle.applepods.PREFERENCE_ONBOARDING_COMPLETE
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers as Id
import io.github.n0rthisle.applepods.presentation.components.LocalPagePadding
import io.github.n0rthisle.applepods.presentation.components.StyledScaffold
import io.github.n0rthisle.applepods.presentation.components.ScopeRestartDialog
import io.github.n0rthisle.applepods.utils.SpatialAudioMode
import io.github.n0rthisle.applepods.utils.ScopeRestartTarget
import io.github.n0rthisle.applepods.presentation.navigation.PrimaryNavigationBar
import io.github.n0rthisle.applepods.presentation.screens.*
import io.github.n0rthisle.applepods.presentation.screens.onboarding.OnboardingScreen
import io.github.n0rthisle.applepods.presentation.theme.ApplePodsTheme
import io.github.n0rthisle.applepods.presentation.viewmodel.*
import kotlinx.coroutines.flow.MutableStateFlow

/** Debug-only visual fixtures. Never starts or binds the real earbud service. */
class UiGalleryActivity : ComponentActivity() {
    private fun openApplePods() {
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP))
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val screen=intent.getStringExtra("screen") ?: "home"
        // Let MainActivity own first-run completion so the guide is never shown twice.
        if (screen == "onboarding" &&
            !getSharedPreferences("settings", MODE_PRIVATE).getBoolean(PREFERENCE_ONBOARDING_COMPLETE, false)
        ) {
            openApplePods()
            return
        }
        val scenario=intent.getStringExtra("scenario") ?: "connected"
        val dark=intent.getBooleanExtra("dark",false)
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars=!dark; isAppearanceLightNavigationBars=!dark
        }
        setContent {
            ApplePodsTheme(darkTheme=dark) {
                if (screen == "onboarding") {
                    StyledScaffold { OnboardingScreen(onOnboardingComplete = ::openApplePods) }
                    return@ApplePodsTheme
                }
                val vm: AirPodsViewModel=viewModel()
                if (screen == "about") {
                    val stack = rememberNavBackStack<Screen>(Screen.About)
                    StyledScaffold(bottomBar = { backdrop ->
                        PrimaryNavigationBar(2, backdrop, visible = stack.size == 1) {}
                    }) {
                        AppNavGraph(backStack = stack, airPodsViewModel = vm)
                    }
                    return@ApplePodsTheme
                }
                val fixture=remember(scenario) { fixture(scenario) }
                remember(vm,fixture) {
                    val field=AirPodsViewModel::class.java.getDeclaredField("_uiState").apply { isAccessible=true }
                    @Suppress("UNCHECKED_CAST")
                    (field.get(vm) as MutableStateFlow<AirPodsUiState>).value=fixture
                    true
                }
                var homeState by remember(scenario) { mutableStateOf(fixture.toEarbudsHomeState()) }
                var spatialState by remember(scenario) { mutableStateOf(SpatialAudioControlState(
                    mode = SpatialAudioMode.FIXED, enabled = true, capabilityChecked = true,
                    spatializerAvailable = scenario != "spatial_unavailable",
                    headTrackingAvailable = scenario != "spatial_no_helper",
                )) }
                var restartPreview by remember { mutableStateOf(ScopeRestartUiState(
                    visible = screen == "scopes",
                    targets = listOf(
                        ScopeRestartTarget("com.android.bluetooth", "蓝牙", 1002),
                        ScopeRestartTarget("com.android.settings", "设置", 1000),
                        ScopeRestartTarget("com.milink.service", "设备互联", 10001),
                        ScopeRestartTarget("com.xiaomi.bluetooth", "蓝牙扩展", 10002),
                    ),
                )) }
                val title=when(screen) {
                    "scopes" -> "设置"
                    "home" -> "耳机"; "rename" -> "耳机名称"; "eq" -> "均衡器"; "head" -> "头部手势"
                    "accessibility" -> "辅助功能"; "aid" -> "助听器"
                    "adjustments" -> "助听器调整"; "protection" -> "听力保护"
                    "hearing" -> "听力测试"; "longpress" -> "左耳长按"; "call" -> "通话控制"
                    "microphone" -> "麦克风"; "version" -> "固件版本"; "licenses" -> "开源许可"
                    else -> "界面检查"
                }
                val tab = listOf("home", "scopes").indexOf(screen)
                val gallery: @Composable () -> Unit = {
                    StyledScaffold(
                        title = title,
                        subtitle = when (screen) {
                            "scopes" -> "界面检查 · 模拟作用域"
                            else -> "界面检查 · 模拟耳机数据"
                        },
                        bottomBar = if (tab >= 0) {
                            { backdrop -> PrimaryNavigationBar(tab, backdrop) {} }
                        } else null,
                    ) {
                        when(screen) {
                            "scopes" -> Column(Modifier.padding(LocalPagePadding.current)) {
                                TroubleshootingActions(
                                    navigateToTroubleshooting = {},
                                    onRestartScopes = { restartPreview = restartPreview.copy(visible = true) },
                                )
                                ScopeRestartDialog(restartPreview,
                                    onSelected = { pkg, selected -> restartPreview = restartPreview.copy(selected = if(selected) restartPreview.selected + pkg else restartPreview.selected - pkg) },
                                    onConfirm = { restartPreview = restartPreview.copy(message = "界面预览，不执行 Root 命令。") },
                                    onDismiss = { restartPreview = restartPreview.copy(visible = false) })
                            }
                            "home" -> AirPodsSettingsScreen(
                                homeState,
                                actions = EarbudsHomeActions(
                                    setNoiseMode = { homeState = homeState.copy(noiseMode = it) },
                                    setAdaptiveStrength = { homeState = homeState.copy(adaptiveStrength = it) },
                                ),
                                spatialAudioState = spatialState,
                                onSpatialAudioModeChanged = { spatialState = spatialState.copy(mode = it) },
                            )
                            "rename" -> RenameScreen(vm)
                            "eq" -> EqualizerRoute(vm)
                            "head" -> HeadTrackingScreen(vm)
                            "accessibility" -> AccessibilitySettingsScreen(vm)
                            "aid" -> HearingAidScreen(vm,{},{})
                            "adjustments" -> HearingAidAdjustmentsScreen(vm)
                            "protection" -> HearingProtectionScreen(vm)
                            "hearing" -> UpdateHearingTestRoute(vm)
                            "longpress" -> LongPress(vm,"Left")
                            "call" -> CallControlScreen(vm,"静音或取消静音",{})
                            "microphone" -> MicrophoneSettingsRoute(vm)
                            "version" -> VersionScreen(vm)
                            "licenses" -> OpenSourceLicensesScreen()
                            else -> AirPodsSettingsScreen(fixture.toEarbudsHomeState())
                        }
                    }
                }
                NavDisplay(backStack = remember { navBackStackOf(Gallery) }) {
                    entry<Gallery> { gallery() }
                }
            }
        }
    }

    private data object Gallery : NavKey
}
private fun fixture(scenario:String):AirPodsUiState {
    val full=demoState.copy(
        controlStates=demoState.controlStates+mapOf(Id.LISTENING_MODE_CONFIGS to byteArrayOf(15),Id.ALLOW_OFF_OPTION to byteArrayOf(1),Id.MIC_MODE to byteArrayOf(0)),
        hearingAidData=ByteArray(104),transparencyData=ByteArray(100),hasBluetoothPermission=true,
    )
    return when(scenario) {
        "disconnected" -> full.copy(isLocallyConnected=false,battery=emptyList(),controlStates=emptyMap())
        "connecting" -> full.copy(isLocallyConnected=false,connectionRequested=true,battery=emptyList(),controlStates=emptyMap())
        "waiting" -> full.copy(controlStates=emptyMap(),battery=emptyList(),hearingAidData=byteArrayOf(),transparencyData=byteArrayOf())
        "permission" -> full.copy(isLocallyConnected=false,hasBluetoothPermission=false,battery=emptyList(),controlStates=emptyMap())
        "no_adaptive" -> full.copy(capabilities = full.capabilities - io.github.n0rthisle.applepods.data.Capability.ADAPTIVE_AUDIO)
        "no_off" -> full.copy(controlStates = full.controlStates + (Id.ALLOW_OFF_OPTION to byteArrayOf(0)))
        "long" -> full.copy(deviceName="张先生的 AirPods Pro 长名称显示与字体放大检查")
        else -> full
    }
}
