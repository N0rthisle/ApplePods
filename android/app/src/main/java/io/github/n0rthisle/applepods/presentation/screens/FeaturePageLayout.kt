/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.bluetooth.AttSettingsState
import io.github.n0rthisle.applepods.presentation.components.LocalPagePadding
import io.github.n0rthisle.applepods.presentation.viewmodel.SecondaryFeatureState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun Modifier.secondaryPageScroll(): Modifier =
    verticalScroll(rememberScrollState())
        .padding(LocalPagePadding.current)
        .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))

@Composable
internal fun secondaryListPadding(): PaddingValues = LocalPagePadding.current + PaddingValues(
    start = 16.dp, end = 16.dp, top = 16.dp,
    bottom = 16.dp + WindowInsets.safeDrawing.asPaddingValues().calculateBottomPadding(),
)

@Composable
internal fun FeaturePageLayout(
    state: SecondaryFeatureState,
    supported: Boolean = true,
    requiresBridge: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface)
            .imePadding().secondaryPageScroll().padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        when {
            !state.connected -> FeatureMessage("耳机未连接", "连接耳机后即可查看和调整此页面的设置。")
            !supported -> FeatureMessage("功能不可用", "当前耳机型号不支持此功能。")
            requiresBridge && !state.vendorIdHook -> FeatureMessage("需要系统桥接", "请先在应用设置中启用所需的系统桥接，并确认相关模块与系统授权。")
            else -> content()
        }
        Spacer(Modifier.height(12.dp))
    }
}

@Composable
internal fun FeatureMessage(title: String, description: String) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MiuixTheme.textStyles.headline1)
            Text(description, style = MiuixTheme.textStyles.body2, color = MiuixTheme.colorScheme.onSurfaceVariantSummary)
        }
    }
}

@Composable
internal fun AwaitingFeatureSettings() {
    FeatureMessage("正在读取耳机设置", "尚未收到此功能的数据，设置就绪后将自动显示。")
}

@Composable
internal fun AwaitingAttSettings(state: SecondaryFeatureState) {
    if (state.attSettingsState == AttSettingsState.UNAVAILABLE || state.attSettingsState == AttSettingsState.READY) {
        FeatureMessage("设置暂不可用", "当前连接未提供此项设置。")
    } else {
        AwaitingFeatureSettings()
    }
}
