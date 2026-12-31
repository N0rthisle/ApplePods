/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/** Resolved from the currently enabled Xposed scope and PackageManager, never from UI text. */
data class ScopeRestartTarget(
    val packageName: String,
    val label: String,
    val uid: Int,
    val processNames: Set<String> = setOf(packageName),
)

enum class ScopeRestartOutcome { TERMINATED, NOT_RUNNING, FAILED, ROOT_DENIED, TIMED_OUT, INVALID_TARGET }

data class ScopeRestartItemResult(
    val target: ScopeRestartTarget,
    val outcome: ScopeRestartOutcome,
    val terminatedCount: Int = 0,
    val message: String,
)

data class ScopeRestartBatchResult(val results: List<ScopeRestartItemResult>)

/** Ends only the selected app processes. Android controls their subsequent recovery/startup. */
class RootScopeRestarter internal constructor(
    private val runner: (List<String>, Long, () -> Boolean) -> DiagnosticCommandResult,
) {
    constructor() : this({ command, timeout, cancelled ->
        runDiagnosticCommand(command, timeoutMillis = timeout, maxChars = 8_192, cancelled = cancelled)
    })

    suspend fun restart(
        selected: List<ScopeRestartTarget>,
        allowed: List<ScopeRestartTarget>,
        allowedNow: (() -> List<ScopeRestartTarget>)? = null,
    ): ScopeRestartBatchResult = withContext(Dispatchers.IO) {
        val context = currentCoroutineContext()
        val canonical = allowed.filter(::isSupportedTarget).associateBy { it.packageName }
        fun currentCatalog(): Map<String, ScopeRestartTarget> = if (allowedNow == null) canonical else {
            runCatching { allowedNow().filter(::isSupportedTarget).associateBy { it.packageName } }
                .getOrDefault(emptyMap())
        }
        fun unchangedTarget(packageName: String, current: Map<String, ScopeRestartTarget>): ScopeRestartTarget? {
            val approved = canonical[packageName] ?: return null
            return current[packageName]?.takeIf {
                it.uid == approved.uid && it.processNames == approved.processNames
            }
        }
        val selection = selected.distinctBy { it.packageName }
        val initialCatalog = currentCatalog()
        val pending = selection.mapNotNull { unchangedTarget(it.packageName, initialCatalog) }
        if (pending.isEmpty()) return@withContext ScopeRestartBatchResult(selection.map { invalid(it) })

        context.ensureActive()
        val root = runner(listOf("su", "-c", "id -u"), 15_000) { !context.isActive }
        context.ensureActive()
        val rootGranted = RootAccessState.recordUid(root)
        val afterGrantCatalog = currentCatalog()
        if (!rootGranted) {
            val outcome = if (root.failure == "timeout") ScopeRestartOutcome.TIMED_OUT else ScopeRestartOutcome.ROOT_DENIED
            return@withContext ScopeRestartBatchResult(selection.map { selectedTarget ->
                unchangedTarget(selectedTarget.packageName, afterGrantCatalog)?.let { target ->
                    result(target, outcome)
                } ?: invalid(selectedTarget)
            })
        }

        val results = selection.map { selectedTarget ->
            val target = unchangedTarget(selectedTarget.packageName, currentCatalog())
            if (target == null) invalid(selectedTarget) else {
                context.ensureActive()
                val command = requireNotNull(buildRestartCommand(target))
                val output = runner(listOf("su", "-c", command), 5_000) { !context.isActive }
                context.ensureActive()
                parseRestartResult(target, output)
            }
        }
        ScopeRestartBatchResult(results)
    }

    companion object {
        /** These are the app scopes declared and handled by this ApplePods build. */
        val supportedScopePackages: Set<String> = setOf(
            "com.android.bluetooth",
            "com.google.android.bluetooth",
            "com.android.settings",
            "com.google.android.settings",
            "com.xiaomi.bluetooth",
            "com.milink.service",
            "com.gotokeep.keep",
        )

        internal fun isSupportedTarget(target: ScopeRestartTarget): Boolean =
            target.packageName in supportedScopePackages && target.uid >= 1_000 &&
                target.processNames.isNotEmpty() && target.processNames.all { processName ->
                    val base = processName.substringBefore(':')
                    base in supportedScopePackages && processName.matches(
                        Regex("[A-Za-z_][A-Za-z0-9_]*(\\.[A-Za-z_][A-Za-z0-9_]*)+(:[A-Za-z0-9_.-]+)?")
                    )
                }

        internal fun buildRestartCommand(target: ScopeRestartTarget): String? {
            if (!isSupportedTarget(target)) return null
            val patterns = target.processNames.sorted().flatMap { name ->
                listOf("'$name'", "'$name':*")
            }.joinToString("|")
            // Every substituted value is validated above. The snapshot and /proc recheck both
            // require the target UID, so a shared system UID never becomes a broad kill target.
            return """
                [ "${'$'}(id -u)" = 0 ] || exit 77
                # APPLEPODS_PROC_HELPERS_BEGIN
                read_process_uid() {
                    current_uid=''
                    while read -r status_key status_value status_other; do
                        if [ "${'$'}status_key" = 'Uid:' ]; then current_uid="${'$'}status_value"; break; fi
                    done
                    case "${'$'}current_uid" in ''|*[!0-9]*) return 1 ;; esac
                    return 0
                }
                parse_process_stat() {
                    current_start=''
                    current_state=''
                    process_stat_line="${'$'}1"
                    process_stat_fields=${'$'}{process_stat_line##*) }
                    [ "${'$'}process_stat_fields" != "${'$'}process_stat_line" ] || return 1
                    set -- ${'$'}process_stat_fields
                    [ "${'$'}#" -ge 20 ] || return 1
                    current_state="${'$'}1"
                    shift 19
                    current_start="${'$'}1"
                    case "${'$'}current_start" in ''|*[!0-9]*) return 1 ;; esac
                    case "${'$'}current_state" in [A-Za-z]) ;; *) return 1 ;; esac
                    return 0
                }
                read_process_stat() {
                    process_stat_line=''
                    IFS= read -r process_stat_line < "/proc/${'$'}1/stat" || return 1
                    parse_process_stat "${'$'}process_stat_line"
                }
                ticket_exited() {
                    if read_process_stat "${'$'}1"; then
                        [ "${'$'}current_start" != "${'$'}2" ] || [ "${'$'}current_state" = Z ]
                    else
                        [ ! -d "/proc/${'$'}1" ]
                    fi
                }
                # APPLEPODS_PROC_HELPERS_END
                processes=${'$'}(ps -A -o PID,UID,NAME) || exit 75
                tickets=''
                matched=0
                failed=0
                while read -r target_pid target_uid target_name; do
                    case "${'$'}target_pid" in ''|*[!0-9]*) continue ;; esac
                    [ "${'$'}target_uid" = '${target.uid}' ] || continue
                    case "${'$'}target_name" in $patterns) ;; *) continue ;; esac
                    current_name=${'$'}(tr '\000' '\n' < "/proc/${'$'}target_pid/cmdline" 2>/dev/null | head -n 1)
                    if [ -z "${'$'}current_name" ]; then
                        [ ! -d "/proc/${'$'}target_pid" ] || failed=${'$'}((failed + 1))
                        continue
                    fi
                    [ "${'$'}current_name" = "${'$'}target_name" ] || continue
                    if ! { read_process_uid < "/proc/${'$'}target_pid/status"; } 2>/dev/null; then
                        [ ! -d "/proc/${'$'}target_pid" ] || failed=${'$'}((failed + 1))
                        continue
                    fi
                    [ "${'$'}current_uid" = '${target.uid}' ] || continue
                    if ! read_process_stat "${'$'}target_pid" 2>/dev/null; then
                        [ ! -d "/proc/${'$'}target_pid" ] || failed=${'$'}((failed + 1))
                        continue
                    fi
                    start_time="${'$'}current_start"
                    matched=${'$'}((matched + 1))
                    if [ "${'$'}matched" -gt 32 ]; then failed=${'$'}((failed + 1)); break; fi
                    if kill -TERM "${'$'}target_pid" 2>/dev/null; then
                        tickets="${'$'}tickets ${'$'}target_pid:${'$'}start_time"
                    else
                        failed=${'$'}((failed + 1))
                    fi
                done <<APPLEPODS_PROCESS_LIST
                ${'$'}processes
                APPLEPODS_PROCESS_LIST
                exited=0
                remaining_tickets="${'$'}tickets"
                attempts=0
                while [ "${'$'}attempts" -lt 15 ] && [ -n "${'$'}remaining_tickets" ]; do
                    pending_tickets=''
                    for ticket in ${'$'}remaining_tickets; do
                        target_pid=${'$'}{ticket%%:*}
                        start_time=${'$'}{ticket#*:}
                        if ticket_exited "${'$'}target_pid" "${'$'}start_time" 2>/dev/null; then
                            exited=${'$'}((exited + 1))
                        else
                            pending_tickets="${'$'}pending_tickets ${'$'}ticket"
                        fi
                    done
                    remaining_tickets="${'$'}pending_tickets"
                    [ -n "${'$'}remaining_tickets" ] || break
                    attempts=${'$'}((attempts + 1))
                    sleep 0.1
                done
                pending=0
                for ticket in ${'$'}remaining_tickets; do
                    target_pid=${'$'}{ticket%%:*}
                    start_time=${'$'}{ticket#*:}
                    if ticket_exited "${'$'}target_pid" "${'$'}start_time" 2>/dev/null; then
                        exited=${'$'}((exited + 1))
                    else
                        pending=${'$'}((pending + 1))
                    fi
                done
                echo "APPLEPODS_SCOPE_MATCHED=${'$'}matched"
                echo "APPLEPODS_SCOPE_EXITED=${'$'}exited"
                echo "APPLEPODS_SCOPE_FAILED=${'$'}failed"
                echo "APPLEPODS_SCOPE_PENDING=${'$'}pending"
                [ "${'$'}failed" -eq 0 ] && [ "${'$'}pending" -eq 0 ]
            """.trimIndent()
        }

        internal fun parseRestartResult(target: ScopeRestartTarget, output: DiagnosticCommandResult): ScopeRestartItemResult {
            if (output.failure == "timeout") return result(target, ScopeRestartOutcome.TIMED_OUT)
            if (output.exitCode == 77 || output.output.contains("permission denied", ignoreCase = true) ||
                output.output.contains("not allowed", ignoreCase = true)) return result(target, ScopeRestartOutcome.ROOT_DENIED)
            val values = output.output.lineSequence().mapNotNull { line ->
                val parts = line.trim().split('=', limit = 2)
                if (parts.size == 2) parts[1].toIntOrNull()?.let { parts[0] to it } else null
            }.toMap()
            val matched = values["APPLEPODS_SCOPE_MATCHED"]
            val exited = values["APPLEPODS_SCOPE_EXITED"] ?: 0
            if (!output.succeeded || matched == null || matched !in 0..32 || exited != matched ||
                values["APPLEPODS_SCOPE_FAILED"] != 0 || values["APPLEPODS_SCOPE_PENDING"] != 0) return result(target, ScopeRestartOutcome.FAILED, exited)
            return result(target, if (matched == 0) ScopeRestartOutcome.NOT_RUNNING else ScopeRestartOutcome.TERMINATED, exited)
        }

        private fun invalid(target: ScopeRestartTarget) = result(target, ScopeRestartOutcome.INVALID_TARGET)
        private fun result(target: ScopeRestartTarget, outcome: ScopeRestartOutcome, exited: Int = 0) = ScopeRestartItemResult(
            target, outcome, exited,
            when (outcome) {
                ScopeRestartOutcome.TERMINATED -> "进程已结束。系统服务由系统恢复，普通应用重新打开后生效。"
                ScopeRestartOutcome.NOT_RUNNING -> "当前没有运行中的进程，重新打开后生效。"
                ScopeRestartOutcome.ROOT_DENIED -> "未获得 Root 权限，请在 Root 管理器中授权后重试。"
                ScopeRestartOutcome.TIMED_OUT -> "操作超时，请检查 Root 授权后重试。"
                ScopeRestartOutcome.INVALID_TARGET -> "作用域已变更或不可重启，请重新选择。"
                ScopeRestartOutcome.FAILED -> "未能结束全部所选进程，请稍后重试。"
            },
        )
    }
}
