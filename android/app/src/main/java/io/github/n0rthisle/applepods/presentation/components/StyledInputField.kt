/*
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.presentation.components
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import top.yukonga.miuix.kmp.glass.GlassTextField
@Composable
fun StyledInputField(inputState: TextFieldState, focusRequester: FocusRequester, placeholder: String = "",
    singleLine: Boolean = true, forceApple: Boolean = false) {
    GlassTextField(state = inputState, label = placeholder, useLabelAsPlaceholder = true,
        modifier = Modifier.fillMaxWidth().focusRequester(focusRequester),
        lineLimits = if (singleLine) TextFieldLineLimits.SingleLine else TextFieldLineLimits.Default)
}
