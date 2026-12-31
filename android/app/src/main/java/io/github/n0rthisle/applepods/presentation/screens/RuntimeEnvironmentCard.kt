/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import android.os.Build
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.presentation.components.StyledList
import io.github.n0rthisle.applepods.utils.RootAccess
import io.github.n0rthisle.applepods.utils.RootAccessState
import io.github.n0rthisle.applepods.utils.XposedServiceHolder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun RuntimeEnvironmentCard() {
    val service by XposedServiceHolder.serviceState.collectAsState()
    val framework = key(service) {
        val bound = service
        val version by produceState<String?>(null) {
            if (bound != null) value = withContext(Dispatchers.IO) {
                runCatching {
                    "${bound.frameworkName} ${bound.frameworkVersion} (${bound.frameworkVersionCode})"
                }.getOrNull()
            }
        }
        version ?: stringResource(if (bound == null) R.string.about_disconnected else R.string.about_unknown)
    }
    val model = remember { deviceModel(Build.BRAND, Build.MODEL) }
    val system = remember { systemVersion(Build.MANUFACTURER, Build.VERSION.INCREMENTAL, Build.DISPLAY) }

    StyledList(title = stringResource(R.string.about_environment)) {
        item {
            Column(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                EnvironmentRow(R.string.about_device_model, model)
                EnvironmentRow(R.string.about_system_version, system)
                EnvironmentRow(R.string.about_android_version, "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
                EnvironmentRow(R.string.about_framework, framework)
                EnvironmentRow(
                    R.string.about_module_status,
                    stringResource(if (service != null) R.string.about_active else R.string.about_inactive),
                    statusColor(service != null),
                )
                RootAccessRow()
            }
        }
    }
}

@Composable
private fun RootAccessRow() {
    val status by RootAccessState.status.collectAsState()
    val scope = rememberCoroutineScope()
    val checking by RootAccessState.checkingManually.collectAsState()
    val value = if (checking) R.string.about_checking_root else when (status) {
        RootAccess.UNCHECKED -> R.string.about_check_root
        RootAccess.GRANTED -> R.string.about_granted
        RootAccess.DENIED -> R.string.about_denied
        RootAccess.TIMED_OUT -> R.string.about_root_timeout
        RootAccess.FAILED -> R.string.about_root_failed
    }
    val granted = when {
        checking -> null
        status == RootAccess.GRANTED -> true
        status == RootAccess.DENIED -> false
        else -> null
    }
    EnvironmentRow(
        R.string.about_root_access,
        stringResource(value),
        statusColor(granted),
        modifier = Modifier.clickable(
            enabled = !checking,
            role = Role.Button,
            onClickLabel = stringResource(R.string.about_check_root),
        ) {
            scope.launch { RootAccessState.check() }
        }.heightIn(min = 48.dp),
    )
}

internal fun deviceModel(brand: String, model: String): String =
    if (brand.isBlank() || brand.equals("unknown", true) || model.startsWith(brand, true)) model
    else "$brand $model"

internal fun systemVersion(manufacturer: String, incremental: String, display: String): String {
    if (manufacturer.equals("Xiaomi", true)) {
        val version = listOf(incremental, display).firstOrNull { it.matches(Regex("OS[0-9].*")) }
        if (version != null) return "HyperOS ${version.removePrefix("OS")}"
    }
    return display.ifBlank { incremental }
}

@Composable
private fun statusColor(active: Boolean?) = when (active) {
    true -> Color(0xFF35C759)
    false -> Color(0xFFFF9500)
    null -> MiuixTheme.colorScheme.onSurfaceVariantSummary
}

@Composable
private fun EnvironmentRow(@StringRes label: Int, value: String, dot: Color? = null, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 44.dp).semantics(mergeDescendants = true) {}
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            stringResource(label),
            fontSize = MiuixTheme.textStyles.headline1.fontSize,
            fontWeight = FontWeight.Medium,
        )
        Spacer(Modifier.width(12.dp))
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (dot != null) Spacer(Modifier.padding(end = 6.dp).size(7.dp).background(dot, CircleShape))
            Text(
                value,
                fontSize = 15.sp,
                fontWeight = FontWeight.Normal,
                textAlign = TextAlign.End,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }
}
