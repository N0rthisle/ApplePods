package io.github.n0rthisle.applepods.presentation.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import top.yukonga.miuix.kmp.nav.core.NavBackStack
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavEntryBuilder
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
import top.yukonga.miuix.kmp.nav.transition.NavTransitions
import top.yukonga.miuix.kmp.theme.MiuixTheme
import io.github.n0rthisle.applepods.presentation.screens.AboutScreen
import io.github.n0rthisle.applepods.presentation.screens.AccessibilitySettingsScreen
import io.github.n0rthisle.applepods.presentation.screens.AirPodsSettingsRoute
import io.github.n0rthisle.applepods.presentation.screens.AppSettingsScreen
import io.github.n0rthisle.applepods.presentation.screens.CallControlScreen
import io.github.n0rthisle.applepods.presentation.screens.EqualizerPlayback
import io.github.n0rthisle.applepods.presentation.screens.EqualizerPlaybackEffect
import io.github.n0rthisle.applepods.presentation.screens.EqualizerRoute
import io.github.n0rthisle.applepods.presentation.screens.HeadTrackingScreen
import io.github.n0rthisle.applepods.presentation.screens.HearingAidAdjustmentsScreen
import io.github.n0rthisle.applepods.presentation.screens.HearingAidScreen
import io.github.n0rthisle.applepods.presentation.screens.HearingProtectionScreen
import io.github.n0rthisle.applepods.presentation.screens.LoadingScreen
import io.github.n0rthisle.applepods.presentation.screens.LongPress
import io.github.n0rthisle.applepods.presentation.screens.MicrophoneSettingsRoute
import io.github.n0rthisle.applepods.presentation.screens.OpenSourceLicensesScreen
import io.github.n0rthisle.applepods.presentation.screens.ReferenceProjectsScreen
import io.github.n0rthisle.applepods.presentation.screens.RenameScreen
import io.github.n0rthisle.applepods.presentation.screens.TroubleshootingScreen
import io.github.n0rthisle.applepods.presentation.screens.UpdateHearingTestRoute
import io.github.n0rthisle.applepods.presentation.screens.VersionScreen
import io.github.n0rthisle.applepods.presentation.screens.onboarding.OnboardingScreen
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import io.github.n0rthisle.applepods.presentation.viewmodel.AppSettingsViewModel
import io.github.n0rthisle.applepods.utils.RootAccessState
import kotlinx.coroutines.launch

@Composable
fun AppNavGraph(
    onboardingComplete: () -> Unit = {},
    backStack: NavBackStack,
    airPodsViewModel: AirPodsViewModel,
    isPageVisible: () -> Boolean = { true },
) {
    val navigate: (Screen) -> Unit = remember(backStack) {
        { screen ->
            if (screen !in backStack) backStack.add(screen)
        }
    }

    if (backStack.lastOrNull() == Screen.About) AboutRootAccessEffect(isPageVisible)

    // Use the host lifecycle so playback can load during the incoming transition.
    val context = LocalContext.current
    val equalizer = remember(context) { lazy { EqualizerPlayback(context) } }
    if (backStack.lastOrNull() == Screen.Equalizer && isPageVisible()) {
        EqualizerPlaybackEffect(airPodsViewModel, equalizer.value)
    }

    val attCapability = (backStack.lastOrNull() as? Screen)?.vendorAttCapability
    if (attCapability != null && airPodsViewModel.isReady) {
        val state by airPodsViewModel.uiState.collectAsState()
        if (attCapability in state.capabilities) {
            LifecycleStartEffect(airPodsViewModel) {
                airPodsViewModel.setVendorAttSettingsVisible(true)
                onStopOrDispose { airPodsViewModel.setVendorAttSettingsVisible(false) }
            }
        }
    }

    val detailContent: @Composable (Screen) -> Unit = { screen ->
        ScreenScaffold(
            current = screen,
            airPodsViewModel = airPodsViewModel,
            showBackButton = screen != backStack.first(),
            onNavigateBack = remember(backStack, screen) {
                { if (backStack.size > 1 && backStack.last() == screen) backStack.removeAt(backStack.lastIndex) }
            },
        ) {
            when {
                screen == Screen.AppSettings -> {
                    val appSettingsViewModel: AppSettingsViewModel = viewModel()
                    AppSettingsScreen(
                        viewModel = appSettingsViewModel,
                        navigateToTroubleshooting = remember(navigate) { { navigate(Screen.Troubleshooting) } },
                    )
                }
                screen == Screen.About -> AboutScreen(
                    onGuide = remember(navigate) { { navigate(Screen.Onboarding) } },
                    onLicenses = remember(navigate) { { navigate(Screen.OpenSourceLicenses) } },
                    onReferences = remember(navigate) { { navigate(Screen.ReferenceProjects) } },
                )
                screen == Screen.ReferenceProjects -> ReferenceProjectsScreen()
                screen == Screen.AirPodsSettings -> {
                    val appSettingsViewModel: AppSettingsViewModel = viewModel()
                    AirPodsSettingsRoute(
                        viewModel = airPodsViewModel,
                        appSettingsViewModel = appSettingsViewModel,
                        navigateToRename = remember(navigate) { { navigate(Screen.Rename) } },
                        navigateToHearingProtection = remember(navigate) { { navigate(Screen.HearingProtection) } },
                        navigateToHearingAid = remember(navigate) { { navigate(Screen.HearingAid) } },
                        navigateToLeftLongPress = remember(navigate) { { navigate(Screen.LongPress("Left")) } },
                        navigateToRightLongPress = remember(navigate) { { navigate(Screen.LongPress("Right")) } },
                        navigateToEqualizer = remember(navigate) { { navigate(Screen.Equalizer) } },
                        navigateToHeadTracking = remember(navigate) { { navigate(Screen.HeadTracking) } },
                        navigateToAccessibility = remember(navigate) { { navigate(Screen.Accessibility) } },
                        navigateToVersion = remember(navigate) { { navigate(Screen.VersionInfo) } },
                        navigateToCallControlScreen = remember(navigate) { { navigate(Screen.CallControl(it)) } },
                        navigateToMicrophoneSettings = remember(navigate) { { navigate(Screen.MicrophoneSettings) } },
                    )
                }
                screen == Screen.Troubleshooting -> TroubleshootingScreen()
                screen == Screen.OpenSourceLicenses -> OpenSourceLicensesScreen()
                screen == Screen.Equalizer -> EqualizerRoute(airPodsViewModel, equalizer.value)
                screen == Screen.UpdateHearingTest -> UpdateHearingTestRoute(airPodsViewModel)
                !airPodsViewModel.isReady -> LoadingScreen()
                screen == Screen.Rename -> RenameScreen(airPodsViewModel)
                screen == Screen.HeadTracking -> HeadTrackingScreen(airPodsViewModel)
                screen == Screen.Accessibility -> AccessibilitySettingsScreen(airPodsViewModel)
                screen == Screen.HearingAid -> HearingAidScreen(
                    viewModel = airPodsViewModel,
                    onNavigateHearingAidAdjustments = remember(navigate) { { navigate(Screen.HearingAidAdjustments) } },
                    onNavigateHearingTest = remember(navigate) { { navigate(Screen.UpdateHearingTest) } },
                )
                screen == Screen.HearingAidAdjustments -> HearingAidAdjustmentsScreen(airPodsViewModel)
                screen == Screen.VersionInfo -> VersionScreen(airPodsViewModel)
                screen == Screen.HearingProtection -> HearingProtectionScreen(airPodsViewModel)
                screen is Screen.LongPress -> LongPress(airPodsViewModel, name = screen.bud)
                screen is Screen.CallControl -> CallControlScreen(
                    viewModel = airPodsViewModel,
                    action = screen.action,
                    onCallControlValueChanged = airPodsViewModel.secondaryFeatures::setCallControlFlipped,
                )
                screen == Screen.MicrophoneSettings -> MicrophoneSettingsRoute(viewModel = airPodsViewModel)
            }
        }
    }

    NavDisplay(
        backStack = backStack,
        modifier = Modifier.fillMaxSize(),
        onBack = { if (backStack.size > 1) backStack.removeAt(backStack.lastIndex) },
        transition = NavTransitions.MiuixDefault,
        effects = NavDisplayEffects(
            cornerClipRadius = rememberNavSystemCornerRadius().coerceAtLeast(24.dp),
            backdropColor = MiuixTheme.colorScheme.surface,
            blockInputDuringTransition = true,
        ),
    ) {
        entry<Screen.Onboarding> {
            val replay = backStack.first() == Screen.About
            val exitGuide: (() -> Unit)? = if (replay) {
                { if (backStack.lastOrNull() == Screen.Onboarding) backStack.removeAt(backStack.lastIndex) }
            } else null
            OnboardingScreen(onExit = exitGuide, onOnboardingComplete = exitGuide ?: onboardingComplete)
        }
        entry<Screen.AirPodsSettings>(content = detailContent)
        entry<Screen.AppSettings>(content = detailContent)
        entry<Screen.About>(content = detailContent)
        detail<Screen.Rename>(detailContent)
        detail<Screen.Equalizer>(detailContent)
        detail<Screen.Troubleshooting>(detailContent)
        detail<Screen.OpenSourceLicenses>(detailContent)
        detail<Screen.ReferenceProjects>(detailContent)
        detail<Screen.HeadTracking>(detailContent)
        detail<Screen.Accessibility>(detailContent)
        detail<Screen.HearingAid>(detailContent)
        detail<Screen.HearingAidAdjustments>(detailContent)
        detail<Screen.UpdateHearingTest>(detailContent)
        detail<Screen.VersionInfo>(detailContent)
        detail<Screen.HearingProtection>(detailContent)
        detail<Screen.LongPress>(detailContent)
        detail<Screen.CallControl>(detailContent)
        detail<Screen.MicrophoneSettings>(detailContent)
    }
}

// Observe the settled tab here so it doesn't invalidate the navigation trees.
@Composable
private fun AboutRootAccessEffect(isPageVisible: () -> Boolean) {
    if (!isPageVisible()) return
    val scope = rememberCoroutineScope()
    LifecycleEventEffect(Lifecycle.Event.ON_START) {
        scope.launch { RootAccessState.check(automatic = true) }
    }
}

private inline fun <reified T : Screen> NavEntryBuilder.detail(
    noinline content: @Composable (T) -> Unit,
) = entry<T>(swipeDismiss = NavSwipeDirection.LeftToRight, content = content)
