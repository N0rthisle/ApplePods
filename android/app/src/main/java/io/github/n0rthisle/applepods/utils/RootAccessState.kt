/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext

internal enum class RootAccess { UNCHECKED, GRANTED, DENIED, TIMED_OUT, FAILED }

/** Display only. Privileged operations must always verify their own access. */
internal object RootAccessState {
    private const val KEY_GRANTED = "granted"
    private var preferences: SharedPreferences? = null
    private val lastCheck = MutableStateFlow(RootAccess.UNCHECKED)
    val status = lastCheck.asStateFlow()
    private val checkLock = Mutex()
    private val manualCheck = MutableStateFlow(false)
    val checkingManually = manualCheck.asStateFlow()

    @Synchronized
    fun initialize(storage: SharedPreferences) {
        preferences = storage
        lastCheck.value = when (storage.all[KEY_GRANTED]) {
            true -> RootAccess.GRANTED
            false -> RootAccess.DENIED
            else -> RootAccess.UNCHECKED
        }
    }

    suspend fun check(
        automatic: Boolean = false,
        query: (cancelled: () -> Boolean) -> DiagnosticCommandResult = ::queryUid,
    ) {
        if (automatic && status.value != RootAccess.GRANTED) return
        if (!checkLock.tryLock()) return
        try {
            if (!automatic) manualCheck.value = true
            withContext(Dispatchers.IO) {
                val context = currentCoroutineContext()
                val result = query { !context.isActive }
                if (context.isActive) recordUid(result)
            }
        } finally {
            if (!automatic) manualCheck.value = false
            checkLock.unlock()
        }
    }

    private fun queryUid(cancelled: () -> Boolean) = runDiagnosticCommand(
        listOf("su", "-c", "id -u"),
        timeoutMillis = 15_000,
        maxChars = 8_192,
        cancelled = cancelled,
    )

    fun recordUid(result: DiagnosticCommandResult): Boolean {
        val verified = result.succeeded && result.output.lineSequence().any { it.trim() == "0" }
        record(result, verified)
        return verified
    }

    // Root managers may hide su from an unapproved app or reject it without output.
    private fun DiagnosticCommandResult.accessDenied(): Boolean {
        if (failure != null) {
            return failure == "su unavailable" || failure.startsWith("SecurityException:") ||
                (failure.startsWith("IOException:") &&
                    Regex("""\berror=(1|2|13)\b""").containsMatchIn(failure))
        }
        if (exitCode != null && exitCode != 0 && output.isBlank()) return true
        return output.contains("denied", ignoreCase = true) ||
            output.contains("not allowed", ignoreCase = true) ||
            output.contains("operation not permitted", ignoreCase = true) ||
            output.contains("unauthorized", ignoreCase = true)
    }

    @Synchronized
    fun record(result: DiagnosticCommandResult, verified: Boolean) {
        if (result.failure == "cancelled") return
        val outcome = when {
            result.failure == "timeout" -> RootAccess.TIMED_OUT
            verified -> RootAccess.GRANTED
            result.accessDenied() -> RootAccess.DENIED
            result.succeeded && result.output.lineSequence().any {
                it.trim().toIntOrNull() != null || it.startsWith("uid=")
            } -> RootAccess.DENIED
            else -> RootAccess.FAILED
        }
        if (outcome == lastCheck.value) return
        preferences?.edit(commit = true) {
            when (outcome) {
                RootAccess.GRANTED -> putBoolean(KEY_GRANTED, true)
                RootAccess.DENIED -> putBoolean(KEY_GRANTED, false)
                else -> remove(KEY_GRANTED)
            }
        }
        lastCheck.value = outcome
    }
}
