/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RootAccessStateTest {
    private val storage = MemoryPreferences()

    @Before fun initialize() {
        RootAccessState.initialize(storage.instance)
    }

    @Test fun onlyManualChecksShowProgressAndRevalidationCanRevokeAGrant() = runBlocking {
        RootAccessState.check(automatic = true) { error("No previous grant") }
        RootAccessState.check {
            assertTrue(RootAccessState.checkingManually.value)
            DiagnosticCommandResult("0", 0)
        }
        assertFalse(RootAccessState.checkingManually.value)
        initialize()
        RootAccessState.check(automatic = true) {
            assertFalse(RootAccessState.checkingManually.value)
            assertEquals(RootAccess.GRANTED, RootAccessState.status.value)
            DiagnosticCommandResult("0", 0)
        }
        assertEquals(RootAccess.GRANTED, RootAccessState.status.value)
        RootAccessState.check(automatic = true) {
            assertFalse(RootAccessState.checkingManually.value)
            DiagnosticCommandResult("permission denied", 1)
        }
        assertEquals(RootAccess.DENIED, RootAccessState.status.value)
        RootAccessState.check(automatic = true) { error("Grant was revoked") }
    }

    @Test fun restoredGrantDoesNotOverrideAFreshDenial() {
        assertEquals(RootAccess.UNCHECKED, RootAccessState.status.value)
        assertTrue(RootAccessState.recordUid(DiagnosticCommandResult("0\n", 0)))
        initialize()
        assertEquals(RootAccess.GRANTED, RootAccessState.status.value)
        assertFalse(RootAccessState.recordUid(DiagnosticCommandResult("permission denied", 1)))
        initialize()
        assertEquals(RootAccess.DENIED, RootAccessState.status.value)
        assertTrue(RootAccessState.recordUid(DiagnosticCommandResult("0\n", 0)))
        initialize()
        assertEquals(RootAccess.GRANTED, RootAccessState.status.value)
    }

    @Test fun hiddenSuAndSilentRejectionReplaceSavedGrantWithDenial() {
        for (result in listOf(
            DiagnosticCommandResult("", failure = "IOException: Cannot run program \"su\": error=2, No such file or directory"),
            DiagnosticCommandResult("", failure = "IOException: Cannot run program \"su\": error=13, Permission denied"),
            DiagnosticCommandResult("", 1),
            DiagnosticCommandResult("su: Operation not permitted", 255),
        )) {
            RootAccessState.recordUid(DiagnosticCommandResult("0", 0))
            assertFalse(RootAccessState.recordUid(result))
            assertEquals(RootAccess.DENIED, RootAccessState.status.value)
            initialize()
            assertEquals(RootAccess.DENIED, RootAccessState.status.value)
        }
    }

    @Test fun inconclusiveRecheckDropsStaleGrantWithoutReportingDenial() {
        for (error in listOf("timeout", "read_failed:broken pipe", "IOException: error=24, Too many open files")) {
            RootAccessState.recordUid(DiagnosticCommandResult("0", 0))
            RootAccessState.recordUid(DiagnosticCommandResult("", failure = error))
            initialize()
            assertEquals(RootAccess.UNCHECKED, RootAccessState.status.value)
        }
    }

    @Test fun cancellationPreservesLastResult() {
        RootAccessState.recordUid(DiagnosticCommandResult("2000", 0))
        RootAccessState.recordUid(DiagnosticCommandResult("", failure = "cancelled"))
        initialize()
        assertEquals(RootAccess.DENIED, RootAccessState.status.value)
    }
}
