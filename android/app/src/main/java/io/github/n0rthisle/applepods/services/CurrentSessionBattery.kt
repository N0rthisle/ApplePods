/*
 * Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package io.github.n0rthisle.applepods.services

import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.data.Battery

/** Reads the existing battery owner only while its real AACP sample belongs to this session. */
internal fun readCurrentSessionBattery(
    sampleGeneration: Long?,
    connection: () -> AacpConnectionSnapshot,
    readBattery: () -> List<Battery>,
): List<Battery> {
    val before = connection()
    if (!before.connected || sampleGeneration == null || sampleGeneration != before.generation) return emptyList()
    val samples = readBattery()
    val after = connection()
    return samples.takeIf { after.connected && after.generation == before.generation }.orEmpty()
}
