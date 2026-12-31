/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.services

import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot

/** UI input read under the session lock; saved values never enter the protocol cache. */
data class CurrentSessionControls(
    val connection: AacpConnectionSnapshot,
    val savedControls: Map<ControlCommandIdentifiers, ByteArray> = emptyMap(),
    val currentControls: Map<ControlCommandIdentifiers, ByteArray> = emptyMap(),
    val confirmedControls: Map<ControlCommandIdentifiers, ByteArray> = emptyMap(),
)
