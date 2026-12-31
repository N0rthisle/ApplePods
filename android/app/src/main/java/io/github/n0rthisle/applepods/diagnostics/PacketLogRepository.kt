/*
 * LibrePods - AirPods liberated from Apple's ecosystem
 * Copyright (C) 2025 LibrePods contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * any later version.
 */

package io.github.n0rthisle.applepods.diagnostics

import java.io.Closeable

/**
 * Lightweight in-memory ring buffer for recent AACP packets.
 * Keeps bounded ordered history with timestamps for diagnostic export without disk writes.
 */
internal class PacketLogRepository(
    private val maxEntries: Int = DEFAULT_MAX_ENTRIES,
    private val clockMillis: () -> Long = System::currentTimeMillis,
) : Closeable {
    private val lock = Any()
    private val entries = ArrayDeque<String>(maxEntries)
    private var closed = false

    init {
        require(maxEntries > 0)
    }

    fun record(packet: ByteArray, source: String) {
        val hex = packet.joinToString(" ") { "%02X".format(it) }
        val timestamp = clockMillis()
        val entry = "atMs=$timestamp $source: $hex"
        synchronized(lock) {
            if (closed) return
            if (entries.size == maxEntries) {
                entries.removeFirst()
            }
            entries.addLast(entry)
        }
    }

    fun snapshot(): List<String> = synchronized(lock) {
        entries.toList()
    }

    fun clear() {
        synchronized(lock) {
            entries.clear()
        }
    }

    override fun close() {
        synchronized(lock) {
            closed = true
            entries.clear()
        }
    }

    companion object {
        const val DEFAULT_MAX_ENTRIES = 64
        const val LEGACY_PREFERENCES_NAME = "packet_logs"
    }
}
