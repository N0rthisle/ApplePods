/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.Assume.assumeTrue
import java.io.File
import java.util.concurrent.TimeUnit

class RootScopeRestarterTest {
    private val bluetooth = ScopeRestartTarget("com.android.bluetooth", "蓝牙", 1002)
    private val settings = ScopeRestartTarget("com.android.settings", "设置", 1000)

    private fun output(matched: Int, exited: Int, failed: Int = 0, pending: Int = 0, code: Int = 0) =
        DiagnosticCommandResult("""
            APPLEPODS_SCOPE_MATCHED=$matched
            APPLEPODS_SCOPE_EXITED=$exited
            APPLEPODS_SCOPE_FAILED=$failed
            APPLEPODS_SCOPE_PENDING=$pending
        """.trimIndent(), code)

    @Test fun onlyDeclaredAppScopesAndTheirProcessesAreAccepted() {
        assertTrue(RootScopeRestarter.isSupportedTarget(bluetooth))
        assertTrue(RootScopeRestarter.isSupportedTarget(settings))
        assertFalse(RootScopeRestarter.isSupportedTarget(bluetooth.copy(packageName = "android")))
        assertFalse(RootScopeRestarter.isSupportedTarget(bluetooth.copy(packageName = "io.github.n0rthisle.applepods")))
        assertFalse(RootScopeRestarter.isSupportedTarget(bluetooth.copy(packageName = "com.mercury.sonypods")))
        assertFalse(RootScopeRestarter.isSupportedTarget(bluetooth.copy(uid = 0)))
        assertFalse(RootScopeRestarter.isSupportedTarget(bluetooth.copy(processNames = setOf("system_server"))))
        assertFalse(RootScopeRestarter.isSupportedTarget(bluetooth.copy(processNames = setOf("com.android.bluetooth'; reboot #"))))
    }

    @Test fun commandMatchesExactProcessFamilyAndUidWithoutForceStoppingPackage() {
        val command = RootScopeRestarter.buildRestartCommand(bluetooth)!!
        assertTrue(command.contains("'com.android.bluetooth'|'com.android.bluetooth':*"))
        assertTrue(command.contains("[ \"\$target_uid\" = '1002' ]"))
        assertTrue(command.contains("/proc/\$target_pid/cmdline"))
        assertTrue(command.contains("/proc/\$target_pid/status"))
        assertTrue(command.contains("kill -TERM \"\$target_pid\""))
        assertTrue(command.contains("start_time"))
        assertFalse(command.contains("force-stop"))
        assertFalse(command.contains("killall"))
        assertFalse(command.contains("awk"))
        assertFalse(command.contains("reboot"))
        assertNull(RootScopeRestarter.buildRestartCommand(bluetooth.copy(processNames = setOf("system_server"))))
    }

    @Test fun allProcessTicketsShareOneBoundedPollingWindow() {
        val command = RootScopeRestarter.buildRestartCommand(bluetooth)!!
        val outerPoll = command.indexOf("""while [ "${'$'}attempts" -lt 15 ]""")
        val ticketPoll = command.indexOf("""for ticket in ${'$'}remaining_tickets; do""", outerPoll)
        val nextRound = command.indexOf("sleep 0.1", ticketPoll)
        assertTrue(outerPoll >= 0)
        assertTrue(ticketPoll > outerPoll)
        assertTrue(nextRound > ticketPoll)
        assertEquals(1, command.windowed("sleep 0.1".length).count { it == "sleep 0.1" })
        assertTrue(command.contains("""[ "${'$'}matched" -gt 32 ]"""))
        assertFalse(command.contains("""while [ "${'$'}attempts" -lt 15 ]; do"""))
    }

    private fun runParser(script: String, argument: String = "", stdin: String = ""): Pair<Int, String> {
        assumeTrue(File("/bin/sh").isFile)
        val command = RootScopeRestarter.buildRestartCommand(bluetooth)!!
        val helpers = command.substringAfter("# APPLEPODS_PROC_HELPERS_BEGIN")
            .substringBefore("# APPLEPODS_PROC_HELPERS_END")
        val process = ProcessBuilder("/bin/sh", "-c", helpers + "\n" + script, "applepods-parser-test", argument)
            .redirectErrorStream(true).start()
        try {
            process.outputStream.bufferedWriter().use { it.write(stdin) }
            assertTrue("parser must finish promptly", process.waitFor(2, TimeUnit.SECONDS))
            return process.exitValue() to process.inputStream.bufferedReader().use { it.readText() }.trim()
        } finally { process.destroyForcibly() }
    }

    @Test fun shellStatParserHandlesSpacesAndRightParenthesesInComm() {
        val numericFields = (4..21).joinToString(" ") { "0" }
        val source = "321 (app ) name with spaces) S $numericFields 123456 99 0"
        val result = runParser("""parse_process_stat "${'$'}1" && printf '%s|%s' "${'$'}current_state" "${'$'}current_start";""", source)
        assertEquals(0, result.first)
        assertEquals("S|123456", result.second)
        val malformed = runParser("""parse_process_stat "${'$'}1";""", "321 (bad) S 0 0")
        assertNotEquals(0, malformed.first)
    }

    @Test fun shellUidParserReadsRealUidAndRejectsMissingIdentity() {
        val script = """read_process_uid && printf '%s' "${'$'}current_uid";"""
        assertEquals(0 to "1002", runParser(script, stdin = "Name:\tBluetooth\nUid:\t1002\t1002\t1002\t1002\n"))
        assertNotEquals(0, runParser(script, stdin = "Name:\tBluetooth\n").first)
        assertNotEquals(0, runParser(script, stdin = "Uid:\tbad\t0\n").first)
    }

    @Test fun rootStatusReflectsIdentityChecksAndDoesNotTreatTimeoutAsDenial() = runBlocking {
        suspend fun checkIdentity(result: DiagnosticCommandResult): RootAccess {
            val restarter = RootScopeRestarter { command, _, _ ->
                if (command.last() == "id -u") result else output(0, 0)
            }
            restarter.restart(listOf(bluetooth), listOf(bluetooth))
            return RootAccessState.status.value
        }
        assertEquals(RootAccess.GRANTED, checkIdentity(DiagnosticCommandResult("0\n", 0)))
        assertEquals(RootAccess.DENIED, checkIdentity(DiagnosticCommandResult("permission denied", 1)))
        assertEquals(RootAccess.DENIED, checkIdentity(DiagnosticCommandResult("2000\n", 0)))
        assertEquals(RootAccess.TIMED_OUT, checkIdentity(DiagnosticCommandResult("", failure = "timeout")))
        assertEquals(RootAccess.FAILED, checkIdentity(DiagnosticCommandResult("0\n", 1)))
        assertEquals(RootAccess.DENIED, checkIdentity(DiagnosticCommandResult("", failure = "su unavailable")))
        assertEquals(RootAccess.GRANTED, checkIdentity(DiagnosticCommandResult("0\n", 0)))
        assertEquals(RootAccess.GRANTED, checkIdentity(DiagnosticCommandResult("", failure = "cancelled")))
    }

    @Test fun rootDenialStopsBeforeAnyProcessCommand() = runBlocking {
        val commands = mutableListOf<List<String>>()
        val restarter = RootScopeRestarter { command, _, _ ->
            commands += command
            DiagnosticCommandResult("permission denied", 1)
        }
        val result = restarter.restart(listOf(bluetooth, settings), listOf(bluetooth, settings))
        assertEquals(1, commands.size)
        assertEquals(listOf("su", "-c", "id -u"), commands.single())
        assertTrue(result.results.all { it.outcome == ScopeRestartOutcome.ROOT_DENIED })
    }

    @Test fun emptyOrRemovedSelectionsNeverAskForRoot() = runBlocking {
        var calls = 0
        val restarter = RootScopeRestarter { _, _, _ -> calls++; error("must not run") }
        assertTrue(restarter.restart(emptyList(), listOf(bluetooth)).results.isEmpty())
        val stale = restarter.restart(listOf(bluetooth), listOf(settings))
        assertEquals(ScopeRestartOutcome.INVALID_TARGET, stale.results.single().outcome)
        assertEquals(0, calls)
    }

    @Test fun executionUsesCurrentAllowedMetadataInsteadOfSelectionPayload() = runBlocking {
        val commands = mutableListOf<List<String>>()
        val restarter = RootScopeRestarter { command, _, _ ->
            commands += command
            if (commands.size == 1) DiagnosticCommandResult("0\n", 0) else output(1, 1)
        }
        val stale = bluetooth.copy(uid = 0, processNames = setOf("system_server"))
        val result = restarter.restart(listOf(stale, stale), listOf(bluetooth))
        assertEquals(2, commands.size)
        assertEquals(ScopeRestartOutcome.TERMINATED, result.results.single().outcome)
        assertEquals(1, result.results.single().terminatedCount)
        assertFalse(commands.last().last().contains("system_server"))
        assertTrue(commands.last().last().contains("'1002'"))
    }

    @Test fun scopeRemovedWhileRootApprovalIsPendingIsNotExecuted() = runBlocking {
        var current = listOf(bluetooth)
        var calls = 0
        val restarter = RootScopeRestarter { _, _, _ ->
            calls++
            current = emptyList()
            DiagnosticCommandResult("0\n", 0)
        }
        val result = restarter.restart(listOf(bluetooth), listOf(bluetooth), allowedNow = { current })
        assertEquals(1, calls)
        assertEquals(ScopeRestartOutcome.INVALID_TARGET, result.results.single().outcome)
    }

    @Test fun reinstalledPackageUidChangesRequireAnewSelection() = runBlocking {
        var current = listOf(bluetooth)
        var calls = 0
        val restarter = RootScopeRestarter { _, _, _ ->
            calls++
            current = listOf(bluetooth.copy(uid = 10_300))
            DiagnosticCommandResult("0\n", 0)
        }
        val result = restarter.restart(listOf(bluetooth), listOf(bluetooth), allowedNow = { current })
        assertEquals(1, calls)
        assertEquals(ScopeRestartOutcome.INVALID_TARGET, result.results.single().outcome)
    }

    @Test fun eachItemRechecksScopeAfterThePreviousItem() = runBlocking {
        var current = listOf(bluetooth, settings)
        var calls = 0
        val restarter = RootScopeRestarter { _, _, _ ->
            calls++
            if (calls == 1) DiagnosticCommandResult("0\n", 0) else {
                current = listOf(bluetooth)
                output(1, 1)
            }
        }
        val result = restarter.restart(listOf(bluetooth, settings), listOf(bluetooth, settings), allowedNow = { current })
        assertEquals(2, calls)
        assertEquals(listOf(ScopeRestartOutcome.TERMINATED, ScopeRestartOutcome.INVALID_TARGET), result.results.map { it.outcome })
    }

    @Test fun noRunningProcessIsDistinctFromTerminatedAndRecoveryIsNotClaimed() {
        val result = RootScopeRestarter.parseRestartResult(settings, output(0, 0))
        assertEquals(ScopeRestartOutcome.NOT_RUNNING, result.outcome)
        assertEquals(0, result.terminatedCount)
        assertTrue(result.message.contains("重新打开"))
        val terminated = RootScopeRestarter.parseRestartResult(bluetooth, output(2, 2))
        assertEquals(ScopeRestartOutcome.TERMINATED, terminated.outcome)
        assertEquals(2, terminated.terminatedCount)
        assertFalse(terminated.message.contains("重启成功"))
    }

    @Test fun pendingFailedAndUnverifiableOutputCannotReportSuccess() {
        assertEquals(ScopeRestartOutcome.FAILED,
            RootScopeRestarter.parseRestartResult(bluetooth, output(2, 1, pending = 1, code = 1)).outcome)
        assertEquals(ScopeRestartOutcome.FAILED,
            RootScopeRestarter.parseRestartResult(bluetooth, output(2, 1)).outcome)
        assertEquals(ScopeRestartOutcome.FAILED,
            RootScopeRestarter.parseRestartResult(bluetooth, DiagnosticCommandResult("", 0)).outcome)
        assertEquals(ScopeRestartOutcome.FAILED,
            RootScopeRestarter.parseRestartResult(bluetooth, output(-1, -1)).outcome)
    }

    @Test fun boundedTimeoutsMapToChineseActionableFeedback() = runBlocking {
        var calls = 0
        val restarter = RootScopeRestarter { _, timeout, _ ->
            calls++
            if (calls == 1) {
                assertEquals(15_000L, timeout)
                DiagnosticCommandResult("0\n", 0)
            } else {
                assertEquals(5_000L, timeout)
                DiagnosticCommandResult("", failure = "timeout")
            }
        }
        val result = restarter.restart(listOf(bluetooth), listOf(bluetooth)).results.single()
        assertEquals(ScopeRestartOutcome.TIMED_OUT, result.outcome)
        assertTrue(result.message.contains("超时"))
    }
}
