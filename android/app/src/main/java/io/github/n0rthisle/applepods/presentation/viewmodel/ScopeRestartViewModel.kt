/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.viewmodel

import android.app.Application
import android.content.pm.PackageManager
import androidx.compose.runtime.Immutable
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.n0rthisle.applepods.utils.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SCOPE_LOADING_REVEAL_DELAY_MS = 250L

@Immutable
data class ScopeRestartUiState(
    val visible: Boolean = false,
    val loading: Boolean = false,
    val busy: Boolean = false,
    val targets: List<ScopeRestartTarget> = emptyList(),
    val selected: Set<String> = emptySet(),
    val results: List<ScopeRestartItemResult>? = null,
    val message: String? = null,
)

class ScopeRestartViewModel(application: Application) : AndroidViewModel(application) {
    private val restartState = MutableStateFlow(ScopeRestartUiState())
    val scopeRestartState = restartState.asStateFlow()
    private val restarter = RootScopeRestarter()
    private var dialogJob: Job? = null

    fun showScopeRestartDialog() {
        val current = restartState.value
        if (current.busy || current.loading) return
        dialogJob?.cancel()
        restartState.value = ScopeRestartUiState(visible = false, loading = true)
        dialogJob = viewModelScope.launch {
            val revealLoadingJob = launch {
                delay(SCOPE_LOADING_REVEAL_DELAY_MS)
                restartState.update { state ->
                    if (state.loading && !state.visible) state.copy(visible = true) else state
                }
            }
            try {
                val targets = withContext(Dispatchers.IO) { loadScopeTargets() }
                revealLoadingJob.cancel()
                val message = when {
                    targets.isNotEmpty() -> null
                    XposedServiceHolder.service == null -> "尚未连接 Xposed 框架，无法读取已启用的作用域。"
                    else -> "没有已启用且已安装的可重启作用域。"
                }
                restartState.value = ScopeRestartUiState(
                    visible = true,
                    loading = false,
                    targets = targets,
                    message = message,
                )
            } catch (e: CancellationException) {
                revealLoadingJob.cancel()
                throw e
            } catch (_: Exception) {
                revealLoadingJob.cancel()
                restartState.value = ScopeRestartUiState(
                    visible = true,
                    loading = false,
                    message = "无法读取作用域，请稍后重试。",
                )
            }
        }
    }

    fun setScopeSelected(packageName: String, selected: Boolean) {
        restartState.update { state ->
            if (state.busy || state.loading || state.results != null || state.targets.none { it.packageName == packageName }) state
            else state.copy(selected = if (selected) state.selected + packageName else state.selected - packageName)
        }
    }

    fun dismissScopeRestartDialog() {
        if (restartState.value.busy) return
        dialogJob?.cancel()
        restartState.value = ScopeRestartUiState()
    }

    fun confirmScopeRestart() {
        val selection = restartState.value
        if (!selection.visible || selection.loading || selection.busy || selection.results != null || selection.selected.isEmpty()) return
        val selected = selection.targets.filter { it.packageName in selection.selected }
        restartState.update { it.copy(busy = true, message = null) }
        dialogJob = viewModelScope.launch {
            try {
                val result = restarter.restart(selected, withContext(Dispatchers.IO) { loadScopeTargets() }, ::loadScopeTargets)
                restartState.update { it.copy(busy = false, results = result.results) }
            } catch (e: CancellationException) { throw e
            } catch (_: Exception) {
                restartState.update { it.copy(busy = false, message = "操作未完成，请检查 Root 授权后重试。") }
            }
        }
    }

    private fun loadScopeTargets(): List<ScopeRestartTarget> {
        val enabled = XposedServiceHolder.service?.scope.orEmpty().toSet()
        val manager = getApplication<Application>().packageManager
        val order = RootScopeRestarter.supportedScopePackages.toList()
        return order.filter { it in enabled }.mapNotNull { pkg ->
            val info = try { manager.getApplicationInfo(pkg, 0) } catch (_: PackageManager.NameNotFoundException) { return@mapNotNull null }
            val label = when (pkg) {
                "com.android.bluetooth", "com.google.android.bluetooth" -> "蓝牙"
                "com.android.settings", "com.google.android.settings" -> "设置"
                "com.milink.service" -> "设备互联"
                "com.xiaomi.bluetooth" -> "蓝牙扩展"
                else -> manager.getApplicationLabel(info).toString().ifBlank { pkg }
            }
            ScopeRestartTarget(pkg, label, info.uid, setOfNotNull(info.processName?.takeIf { it.isNotBlank() }, pkg))
        }.filter { RootScopeRestarter.isSupportedTarget(it) }
    }
}
