/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.navigation
import androidx.activity.compose.BackHandler
import top.yukonga.miuix.kmp.nav.core.rememberNavBackStack
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import top.yukonga.miuix.kmp.utils.PagerNavigationSpringSpec
import top.yukonga.miuix.kmp.utils.springAnimateToPage
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.MaterialIcons
import io.github.n0rthisle.applepods.presentation.components.StyledScaffold
import io.github.n0rthisle.applepods.presentation.viewmodel.AirPodsViewModel
import top.yukonga.miuix.kmp.basic.*

@Composable
fun NavigationRoot(showOnboarding: Boolean = false, onboardingComplete: () -> Unit = {}, airPodsViewModel: AirPodsViewModel) {
    val earbudsStack = rememberNavBackStack<Screen>(Screen.AirPodsSettings)
    val settingsStack = rememberNavBackStack<Screen>(Screen.AppSettings)
    val aboutStack = rememberNavBackStack<Screen>(Screen.About)
    val onboardingStack = rememberNavBackStack<Screen>(Screen.Onboarding)
    val stacks = remember(earbudsStack, settingsStack, aboutStack) {
        listOf(earbudsStack, settingsStack, aboutStack)
    }
    val pager = rememberPagerState(pageCount = { stacks.size })
    val scope = rememberCoroutineScope()
    // Defer off-screen tab composition until after initial frames settle.
    var warmPager by remember { mutableStateOf(false) }
    LaunchedEffect(showOnboarding) {
        if (!showOnboarding && !warmPager) {
            withFrameNanos {}
            delay(350L)
            warmPager = true
        }
    }
    // A tap selects its final destination immediately. Swipes follow the page under the finger.
    var tapTarget by remember { mutableStateOf<Int?>(null) }
    val selectTab: (Int) -> Unit = remember(pager, scope) {
        { index ->
            warmPager = true
            if (tapTarget != index) {
                tapTarget = index
                scope.launch {
                    try {
                        pager.springAnimateToPage(index)
                    } finally {
                        if (tapTarget == index) tapTarget = null
                    }
                }
            }
        }
    }
    val showTabs by remember(pager, stacks) {
        derivedStateOf { stacks[pager.currentPage].size == 1 }
    }
    // Stop outer offscreen backdrop recording once detail screens hide the tab bar.
    var captureOuterBackdrop by remember { mutableStateOf(!showOnboarding && showTabs) }
    LaunchedEffect(showOnboarding, showTabs) {
        if (showOnboarding) {
            captureOuterBackdrop = false
        } else if (showTabs) {
            captureOuterBackdrop = true
        } else {
            delay(350L)
            captureOuterBackdrop = false
        }
    }
    if (!showOnboarding) {
        val context = LocalContext.current
        LaunchedEffect(pager, airPodsViewModel, context) {
            snapshotFlow { pager.settledPage == 0 && earbudsStack.last() == Screen.AirPodsSettings }
                .collect { visible -> if (visible) airPodsViewModel.onHomeVisible(context) }
        }
    }
    TabBackHandler(pager, !showOnboarding && showTabs) { selectTab(0) }
    StyledScaffold(
        captureBackdrop = captureOuterBackdrop,
        bottomBar = if (showOnboarding) null else { backdrop ->
            PrimaryNavigationBar(
                selectedIndex = tapTarget ?: pager.currentPage,
                backdrop = backdrop,
                visible = showTabs,
                onSelect = { if (showTabs) selectTab(it) },
            )
        },
    ) {
        if (showOnboarding) {
            AppNavGraph(
                onboardingComplete = onboardingComplete,
                backStack = onboardingStack,
                airPodsViewModel = airPodsViewModel,
            )
        } else {
            HorizontalPager(
                state = pager,
                modifier = Modifier.fillMaxSize(),
                userScrollEnabled = showTabs,
                // Keep both end tabs mounted after startup so crossing the middle page stays smooth.
                beyondViewportPageCount = if (warmPager) stacks.lastIndex else 0,
                flingBehavior = PagerDefaults.flingBehavior(
                    state = pager,
                    snapAnimationSpec = PagerNavigationSpringSpec,
                ),
            ) { page ->
                AppNavGraph(
                    backStack = stacks[page],
                    airPodsViewModel = airPodsViewModel,
                    isPageVisible = { pager.settledPage == page },
                )
            }
        }
    }
}

@Composable
private fun TabBackHandler(pager: PagerState, showTabs: Boolean, onBack: () -> Unit) {
    BackHandler(enabled = showTabs && pager.currentPage != 0, onBack = onBack)
}

@Composable
internal fun ScreenScaffold(
    current: Screen,
    airPodsViewModel: AirPodsViewModel,
    showBackButton: Boolean,
    onNavigateBack: () -> Unit,
    content: @Composable () -> Unit,
) {
    val title = when(current) {
        Screen.Onboarding -> ""
        Screen.AirPodsSettings -> "耳机"
        Screen.AppSettings -> "设置"
        Screen.About -> stringResource(R.string.about)
        Screen.ReferenceProjects -> stringResource(R.string.reference_projects)
        Screen.Accessibility -> stringResource(R.string.accessibility)
        Screen.Equalizer -> stringResource(R.string.equalizer)
        Screen.HeadTracking -> stringResource(R.string.head_tracking)
        Screen.HearingAid -> stringResource(R.string.hearing_aid)
        Screen.HearingAidAdjustments -> stringResource(R.string.adjustments)
        Screen.HearingProtection -> stringResource(R.string.hearing_protection)
        is Screen.LongPress -> stringResource(if(current.bud=="Left") R.string.left else R.string.right)
        Screen.OpenSourceLicenses -> stringResource(R.string.open_source_licenses)
        Screen.Rename -> stringResource(R.string.name)
        Screen.Troubleshooting -> stringResource(R.string.troubleshooting)
        Screen.UpdateHearingTest -> stringResource(R.string.update_hearing_test)
        Screen.VersionInfo -> stringResource(R.string.version)
        is Screen.CallControl -> current.action
        Screen.MicrophoneSettings -> stringResource(R.string.microphone_mode)
    }
    val actions = when(current) {
        Screen.HeadTracking -> listOf<@Composable () -> Unit>({
            val state by airPodsViewModel.uiState.collectAsState()
            IconButton(enabled=state.isLocallyConnected,onClick={if(state.headTrackingActive) airPodsViewModel.stopHeadTracking() else airPodsViewModel.startHeadTracking()},modifier=Modifier.size(48.dp)) {
                Icon(if(state.headTrackingActive) MaterialIcons.pause else Icons.Default.PlayArrow, if(state.headTrackingActive) "暂停头部追踪" else "开始头部追踪")
            }
        })
        else -> emptyList()
    }
    StyledScaffold(
        title = title,
        showBackButton = showBackButton,
        onNavigateBack = onNavigateBack,
        actionButtons = actions,
        content = content,
    )
}
