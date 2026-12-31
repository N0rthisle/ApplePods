/* Copyright (C) 2026 ApplePods contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import android.content.SharedPreferences
import android.os.Build
import java.util.Base64

data class SpatialAudioCapability(
    val checked: Boolean = false,
    val spatializerAvailable: Boolean = false,
    val helperAvailable: Boolean = false,
    val error: String? = null,
)

/** Shared capability snapshot; only an explicit settings check replaces it. */
class SpatialAudioPreferences(
    private val preferences: SharedPreferences,
    private val fingerprint: String = Build.FINGERPRINT,
) {
    val enabled: Boolean
        get() = preferences.getBoolean(
            ENABLED_KEY,
            SpatialAudioMode.preferredFromPreferences(preferences) != SpatialAudioMode.OFF,
        )

    val capability: SpatialAudioCapability
        get() {
            val stored = preferences.getString(CAPABILITY_KEY, null) ?: return SpatialAudioCapability()
            return runCatching {
                val match = SNAPSHOT.matchEntire(stored) ?: return SpatialAudioCapability()
                val (system, spatializer, helper, encodedError) = match.destructured
                if (decode(system) != fingerprint) return SpatialAudioCapability()
                SpatialAudioCapability(
                    checked = true,
                    spatializerAvailable = spatializer.toBooleanStrict(),
                    helperAvailable = helper.toBooleanStrict(),
                    error = decode(encodedError).ifEmpty { null },
                )
            }.getOrDefault(SpatialAudioCapability())
        }

    fun saveCapability(state: SpatialAudioRootState) {
        // Base64 keeps diagnostic text and fingerprints inside a bounded JSON string grammar.
        val snapshot = "{\"fingerprint\":\"${encode(fingerprint)}\"," +
            "\"spatializer\":${state.spatializerAvailable}," +
            "\"helper\":${state.helperAvailable},\"error\":\"${encode(state.error.orEmpty())}\"}"
        preferences.edit().putString(CAPABILITY_KEY, snapshot).apply()
    }

    fun setEnabled(enabled: Boolean) {
        preferences.edit().putBoolean(ENABLED_KEY, enabled).remove(MODE_ERROR_KEY).apply()
    }

    fun recordShutdownResult(state: SpatialAudioRootState) {
        if (enabled) return
        val editor = preferences.edit()
        if (state.supported) editor.remove(MODE_ERROR_KEY)
        else editor.putString(MODE_ERROR_KEY, state.error ?: "系统未能关闭空间音频")
        editor.apply()
    }

    fun asRootState(): SpatialAudioRootState {
        val snapshot = capability
        return SpatialAudioRootState(
            helperAvailable = enabled && snapshot.helperAvailable,
            spatializerAvailable = enabled && snapshot.checked && snapshot.spatializerAvailable,
            error = when {
                !enabled -> "请先在设置中开启空间音频"
                !snapshot.checked -> "请在设置中检测空间音频支持情况"
                else -> snapshot.error
            },
        )
    }

    companion object {
        const val ENABLED_KEY = "spatial_audio_feature_enabled"
        const val CAPABILITY_KEY = "spatial_audio_capability"
        const val MODE_ERROR_KEY = "spatial_audio_mode_error"
        private val SNAPSHOT = Regex(
            """\{"fingerprint":"([A-Za-z0-9+/=]*)","spatializer":(true|false),"helper":(true|false),"error":"([A-Za-z0-9+/=]*)"\}""",
        )
        private fun encode(value: String) = Base64.getEncoder().encodeToString(value.toByteArray(Charsets.UTF_8))
        private fun decode(value: String) = String(Base64.getDecoder().decode(value), Charsets.UTF_8)
    }
}
