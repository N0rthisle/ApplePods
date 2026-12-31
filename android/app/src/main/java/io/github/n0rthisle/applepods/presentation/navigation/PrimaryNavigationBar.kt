/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.captionBar
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.n0rthisle.applepods.R
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationBarDefaults
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Earphones
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.symbol.toImageVector

// Match the minimum bottom inset applied by GlassNavigationBar itself.
@Composable
internal fun primaryBarClearance(): Dp = with(LocalDensity.current) {
    val inset = maxOf(
        WindowInsets.navigationBars.getBottom(this),
        WindowInsets.displayCutout.getBottom(this),
        WindowInsets.captionBar.getBottom(this),
    ).toDp()
    GlassNavigationBarDefaults.Height + inset.coerceAtLeast(24.dp) + 16.dp
}

@Composable
internal fun PrimaryNavigationBar(
    selectedIndex: Int,
    backdrop: Backdrop?,
    visible: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    val about = stringResource(R.string.about)
    val items = remember(about) {
        listOf(
            GlassNavigationItem(MiuixIcons.Symbol.Earphones.toImageVector(), label = "耳机"),
            GlassNavigationItem(MiuixIcons.Symbol.Settings.toImageVector(), label = "设置"),
            GlassNavigationItem(MiuixIcons.Symbol.Info.toImageVector(), label = about),
        )
    }
    GlassNavigationBar(
        items = items,
        selectedIndex = selectedIndex,
        onSelect = onSelect,
        backdrop = backdrop,
        visible = visible,
        modifier = Modifier.padding(horizontal = 24.dp),
    )
}
