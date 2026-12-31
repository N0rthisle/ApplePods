/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.bluetooth

import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AacpConnectionSnapshot(
    val generation: Long = 0,
    val connected: Boolean = false,
    val deviceAddress: String? = null
)

/** Serializes session ownership, its protocol cache and the published connection snapshot. */
internal class AacpSessionTracker<Key : Any> {
    private val lock = Any()
    private var currentKey: Key? = null
    private val mutableState = MutableStateFlow(AacpConnectionSnapshot())
    val state: StateFlow<AacpConnectionSnapshot> = mutableState.asStateFlow()

    fun currentKey(): Key? = synchronized(lock) { currentKey }

    /** Reads the published session together with owner data before it can be replaced. */
    fun <Result> readSnapshot(action: (AacpConnectionSnapshot) -> Result): Result =
        synchronized(lock) { action(mutableState.value) }

    fun install(key: Key, address: String, installOwner: () -> Unit): Long = synchronized(lock) {
        val generation = nextGeneration.incrementAndGet()
        installOwner()
        currentKey = key
        mutableState.value = AacpConnectionSnapshot(generation, true, address)
        generation
    }

    fun isCurrent(key: Key, generation: Long): Boolean = synchronized(lock) {
        currentKey === key && mutableState.value.generation == generation
    }

    fun <Result> withCurrent(key: Key, generation: Long, action: () -> Result): Result? =
        synchronized(lock) {
            if (currentKey !== key || mutableState.value.generation != generation) null else action()
        }

    fun retire(
        key: Key, generation: Long, mayRetire: () -> Boolean = { true }, clearOwner: () -> Unit
    ): Boolean = synchronized(lock) {
        if (currentKey !== key || mutableState.value.generation != generation) return@synchronized false
        if (!mayRetire()) return@synchronized false
        currentKey = null
        try {
            clearOwner()
        } finally {
            mutableState.value = mutableState.value.copy(connected = false)
        }
        true
    }

    companion object {
        private val nextGeneration = AtomicLong()
    }
}
