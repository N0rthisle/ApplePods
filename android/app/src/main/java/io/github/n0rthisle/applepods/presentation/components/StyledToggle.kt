/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.components
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.preference.SwitchPreference
@Composable
fun StyledToggle(title: String? = null, label: String, description: String? = null, checked: Boolean = false,
    enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit, header: Boolean = false) {
    Column {
        title?.let { SectionLabel(it) }
        Card(Modifier.fillMaxWidth()) {
            SwitchPreference(title = label, summary = description, checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
        }
    }
}
@Composable
fun StyledListScope.StyledToggle(label: String, description: String? = null, checked: Boolean = false,
    enabled: Boolean = true, onCheckedChange: (Boolean) -> Unit) {
    SwitchPreference(title = label, summary = description, checked = checked, enabled = enabled, onCheckedChange = onCheckedChange)
}
