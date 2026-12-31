/*
 * LibrePods - AirPods liberated from Apple's ecosystem
 * Copyright (C) 2025 LibrePods contributors
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 */

package io.github.n0rthisle.applepods.utils

import android.content.Context
import java.io.IOException
import java.util.concurrent.TimeUnit

data class SpatialAudioRootState(
    val helperAvailable: Boolean,
    val spatializerAvailable: Boolean,
    val spatializerEnabled: Boolean = false,
    val desiredMode: Int = -1,
    val actualMode: Int = -1,
    val error: String? = null
) {
    val supported: Boolean
        get() = spatializerAvailable && error == null
}

/** Queries and controls the hidden platform Spatializer from a short-lived root process. */
class RootSpatialAudioController internal constructor(
    private val apkPath: String,
    private val preferences: SpatialAudioPreferences,
    private val commandRunner: (String) -> SpatialRootCommandResult,
) {
    constructor(context: Context) : this(
        context.applicationInfo.sourceDir,
        SpatialAudioPreferences(context.getSharedPreferences("settings", Context.MODE_PRIVATE)),
        ::runSpatialRootCommand,
    )

    fun query(): SpatialAudioRootState {
        val platform = parseState(false, runSpatializer(null), capabilityQuery = true)
        if (!platform.supported) return platform
        return platform.copy(helperAvailable = commandRunner(headTrackerCommand(apkPath, "--probe")).exitCode == 0)
    }

    fun setMode(mode: SpatialAudioMode): SpatialAudioRootState {
        val helperAvailable = preferences.capability.helperAvailable
        if (mode == SpatialAudioMode.HEAD_TRACKED && !helperAvailable) {
            return SpatialAudioRootState(
                helperAvailable = false,
                spatializerAvailable = false,
                error = "无法启动头部跟踪，请检查 Root 授权和系统 UHID 支持后重新开启空间音频"
            )
        }
        val spatializerEnabled = mode != SpatialAudioMode.OFF
        val headTrackingMode = if (mode == SpatialAudioMode.HEAD_TRACKED) 1 else -1
        val result = parseState(
            helperAvailable,
            runSpatializer(spatializerEnabled, headTrackingMode)
        )
        if (result.supported &&
            (result.spatializerEnabled != spatializerEnabled || result.desiredMode != headTrackingMode)
        ) return result.copy(error = "系统未应用所选空间音频模式，请检查系统音效设置")
        return result
    }

    private fun runSpatializer(
        spatializerEnabled: Boolean? = null,
        headTrackingMode: Int = -1
    ): SpatialRootCommandResult {
        val modeArguments = spatializerEnabled?.let {
            " ${if (it) 1 else 0} $headTrackingMode"
        }.orEmpty()
        val command = "CLASSPATH=${shellQuote(apkPath)} exec /system/bin/app_process " +
            "/system/bin $COMMAND_CLASS$modeArguments"
        return commandRunner(command)
    }

    private fun parseState(
        helperAvailable: Boolean,
        command: SpatialRootCommandResult,
        capabilityQuery: Boolean = false,
    ): SpatialAudioRootState {
        val values = command.output.lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) null else line.substring(0, separator) to
                    line.substring(separator + 1)
            }
            .toMap()
        val desiredMode = values["desired"]?.toIntOrNull()
        val actualMode = values["actual"]?.toIntOrNull()
        val spatializerEnabled = values["enabled"]?.toBooleanStrictOrNull()
        val level = values["level"]?.toIntOrNull()
        val rawError = values["error"] ?: command.error
        val valid = command.exitCode == 0 && spatializerEnabled != null &&
            desiredMode != null && actualMode != null
        val supported = valid && (!capabilityQuery || (level != null && level > 0))
        val error = when {
            rawError != null -> spatialAudioErrorMessage(rawError)
            !valid -> "系统未返回有效的空间音频状态"
            !supported -> "当前系统未提供可用的空间音频引擎"
            else -> null
        }
        return SpatialAudioRootState(
            helperAvailable = helperAvailable,
            // Check the engine's supported level, not transient route/sensor availability.
            spatializerAvailable = supported,
            spatializerEnabled = spatializerEnabled ?: false,
            desiredMode = desiredMode ?: -1,
            actualMode = actualMode ?: -1,
            error = error
        )
    }

    private fun shellQuote(value: String): String = "'${value.replace("'", "'\\''")}'"

    private companion object {
        const val COMMAND_CLASS =
            "io.github.n0rthisle.applepods.utils.SpatializerRootCommand"
    }
}

internal data class SpatialRootCommandResult(
    val exitCode: Int,
    val output: String,
    val error: String? = null,
)

private fun runSpatialRootCommand(command: String): SpatialRootCommandResult {
    var process: Process? = null
    return try {
        val runningProcess = ProcessBuilder("su", "-c", command).redirectErrorStream(true).start()
        process = runningProcess
        if (!runningProcess.waitFor(8L, TimeUnit.SECONDS)) {
            runningProcess.destroyForcibly()
            return SpatialRootCommandResult(-1, "", "Root command timed out")
        }
        val output = runningProcess.inputStream.bufferedReader().use { it.readText() }.trim()
        val exitCode = runningProcess.exitValue()
        SpatialRootCommandResult(exitCode, output,
            if (exitCode == 0) null else output.ifBlank { "Root command failed" })
    } catch (error: IOException) {
        SpatialRootCommandResult(-1, "", "Unable to start root command: ${error.message}")
    } catch (error: InterruptedException) {
        process?.destroyForcibly()
        Thread.currentThread().interrupt()
        SpatialRootCommandResult(-1, "", "Root command interrupted")
    }
}

private fun spatialAudioErrorMessage(raw: String): String = when {
    raw.contains("timed out", ignoreCase = true) -> "Root 命令超时，请检查 Root 授权后重试"
    raw.contains("interrupted", ignoreCase = true) -> "空间音频切换已取消"
    raw.contains("Unable to start root", ignoreCase = true) -> "无法获取 Root 权限，请确认设备已 Root 并授权 ApplePods"
    raw.contains("denied", ignoreCase = true) || raw.contains("not allowed", ignoreCase = true) ||
        raw.contains("not permitted", ignoreCase = true) -> "Root 授权被拒绝，请在 Root 管理器中允许 ApplePods"
    raw.contains("NoSuchMethod", ignoreCase = true) || raw.contains("UnsupportedOperation", ignoreCase = true) ->
        "当前系统不支持所需的空间音频控制接口"
    else -> "无法读取或设置空间音频：$raw"
}
