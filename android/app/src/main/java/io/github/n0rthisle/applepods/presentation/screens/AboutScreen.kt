/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.n0rthisle.applepods.BuildConfig
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.components.LocalPagePadding
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.presentation.components.StyledListItem
import io.github.n0rthisle.applepods.presentation.navigation.primaryBarClearance
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

private const val GITHUB_USER = "N0rthisle"

@Composable
internal fun AboutScreen(onGuide: () -> Unit, onLicenses: () -> Unit, onReferences: () -> Unit) {
    val openGitHub = githubLinkHandler()
    var showDonation by rememberSaveable { mutableStateOf(false) }
    val bottomClearance = primaryBarClearance()
    val extraPadding = remember(bottomClearance) {
        PaddingValues(start = 16.dp, end = 16.dp, bottom = bottomClearance + 16.dp)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().background(MiuixTheme.colorScheme.surface),
        contentPadding = LocalPagePadding.current + extraPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "identity", contentType = "identity") {
            AppIdentity()
        }
        item(key = "developer", contentType = "list") {
            StyledList(title = stringResource(R.string.developer_options_header)) {
                StyledListItem(
                    name = stringResource(R.string.about_developer),
                    description = "@$GITHUB_USER",
                    leadingContent = {
                        Image(
                            painter = painterResource(R.drawable.developer_avatar),
                            contentDescription = null,
                            modifier = Modifier.padding(end = 4.dp).size(48.dp).clip(CircleShape),
                        )
                    },
                    onClick = { openGitHub(GITHUB_USER) },
                )
            }
        }
        item(key = "environment", contentType = "environment") {
            RuntimeEnvironmentCard()
        }
        item(key = "credits", contentType = "list") {
            StyledList(title = stringResource(R.string.about_credits)) {
                StyledListItem(name = stringResource(R.string.open_source_licenses), onClick = onLicenses)
                StyledListItem(name = stringResource(R.string.reference_projects), onClick = onReferences)
            }
        }
        item(key = "donation", contentType = "list") {
            StyledList(title = stringResource(R.string.about_donation)) {
                StyledListItem(
                    name = stringResource(R.string.about_donate_to_developer),
                    onClick = { showDonation = true },
                )
            }
        }
        item(key = "guide", contentType = "list") {
            StyledList(title = "引导") {
                StyledListItem(name = "首次安装引导页", onClick = onGuide)
            }
        }
    }
    DonationSheet(showDonation, onDismiss = { showDonation = false })
}

@Composable
internal fun AppIcon(size: Dp = 96.dp) {
    val dark = MiuixTheme.colorScheme.surface.luminance() < 0.5f
    Image(
        painter = painterResource(if (dark) R.drawable.applepods_dark else R.drawable.applepods_light),
        contentDescription = null,
        modifier = Modifier.size(size).clip(RoundedCornerShape(24)),
    )
}

@Composable
internal fun AppName(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.app_name), modifier = modifier,
        style = MiuixTheme.textStyles.headline1.copy(
            fontSize = 34.sp, lineHeight = 42.sp, fontWeight = FontWeight.Bold,
        ),
    )
}

@Composable
private fun AppIdentity() {
    Column(
        Modifier.fillMaxWidth().padding(top = 28.dp, bottom = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        AppIcon()
        Spacer(Modifier.height(16.dp))
        AppName()
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.app_description),
            style = MiuixTheme.textStyles.body1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            BuildConfig.VERSION_NAME,
            style = MiuixTheme.textStyles.body2,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        )
    }
}

@Composable
internal fun ReferenceProjectsScreen() {
    val openGitHub = githubLinkHandler()
    Column(
        Modifier.fillMaxSize().secondaryPageScroll().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Card(Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.reference_projects_intro),
                modifier = Modifier.padding(16.dp),
                style = MiuixTheme.textStyles.body1,
            )
        }
        StyledList {
            StyledListItem(
                name = "LibrePods",
                description = "librepods-org",
                onClick = { openGitHub("librepods-org/librepods") },
            )
            StyledListItem(
                name = "HyperPods",
                description = "Art-Chen",
                onClick = { openGitHub("Art-Chen/HyperPods") },
            )
            StyledListItem(
                name = "LibrePods Xiaomi Fix",
                description = "CkYtxwz",
            )
            StyledListItem(
                name = "AirPodsDesktop",
                description = "SpriteOvO",
                onClick = { openGitHub("SpriteOvO/AirPodsDesktop") },
            )
            StyledListItem(
                name = "Miuix",
                description = "compose-miuix-ui",
                onClick = { openGitHub("compose-miuix-ui/miuix") },
            )
            StyledListItem(
                name = "HyperLight",
                description = "KiminonawaResa",
                onClick = { openGitHub("KiminonawaResa/HyperLight") },
            )
        }
    }
}

@Composable
private fun githubLinkHandler(): (String) -> Unit {
    val handler = LocalUriHandler.current
    val context = LocalContext.current
    return { path ->
        try {
            handler.openUri("https://github.com/$path")
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, R.string.about_link_unavailable, Toast.LENGTH_SHORT).show()
        }
    }
}
