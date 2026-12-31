/*
 * LibrePods - AirPods liberated from Apple's ecosystem
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.milink

import android.util.Log
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.utils.SpatialAudioMode
import io.github.n0rthisle.applepods.utils.SpatialAudioRootState
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class MiLinkBridgeRequest(
    val action: String?,
    val protocolVersion: Int = -1,
    val token: String? = null,
    val address: String? = null,
    val mode: Int = -1,
)

internal interface MiLinkBridgeTransport {
    fun registerReceiver(onRequest: (MiLinkBridgeRequest) -> Unit)
    fun unregisterReceiver()
    fun sendState(extras: Map<String, Any>)
}

/** Owns only the app-side bridge. Start/close and received commands run on the main thread. */
internal class MiLinkAirPodsBridge(
    private val stateSource: MiLinkAirPodsStateSource,
    private val controls: MiLinkAirPodsControls,
    private val transport: MiLinkBridgeTransport,
    private val token: () -> String,
    private val querySpatialAudio: () -> SpatialAudioRootState,
    private val spatialAudioEnabled: () -> Boolean = { true },
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main.immediate,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : AutoCloseable {
    private data class Capability(val checked: Boolean = false, val available: Boolean = false)

    private val scope = CoroutineScope(SupervisorJob() + mainDispatcher)
    // Never hold this lock while reading the Service or executing controls: AACP callbacks can
    // publish state while holding the session lock. Only bridge-owned results/sends use this lock.
    private val publicationLock = Any()
    @Volatile private var active = false
    @Volatile private var closed = false
    @Volatile private var capability = Capability()
    private var capabilityJob: Job? = null
    private var capabilityGeneration = 0L

    val spatialAudioCapabilityChecked: Boolean get() = capability.checked
    val spatialAudioAvailable: Boolean get() = capability.available && spatialAudioEnabled()

    fun start() {
        if (active || closed) return
        active = true
        transport.registerReceiver(::receive)
        refreshSpatialAudioCapability("service created", force = false)
    }

    private fun receive(request: MiLinkBridgeRequest) {
        if (!active) return
        when (request.action) {
            MiLinkAirPodsBridgeContract.ACTION_REQUEST_STATE -> {
                // The Hook obtains its first token through this unauthenticated state handshake.
                if (!capability.checked) {
                    refreshSpatialAudioCapability("MiLink requested state", force = false)
                }
                publishState("requested")
            }
            MiLinkAirPodsBridgeContract.ACTION_SET_ANC -> setAncMode(request)
            MiLinkAirPodsBridgeContract.ACTION_SET_SPATIAL_AUDIO -> setSpatialAudioMode(request)
        }
    }

    private fun authenticated(request: MiLinkBridgeRequest, state: MiLinkAirPodsState): Boolean =
        request.protocolVersion == MiLinkAirPodsBridgeContract.PROTOCOL_VERSION &&
            request.token == token() && request.address.equals(state.address, ignoreCase = true)

    private fun setAncMode(request: MiLinkBridgeRequest) {
        val state = stateSource.readState()
        val valid = authenticated(request, state) &&
            MiLinkAncModeMapper.isSelectableApplePodsMode(request.mode, state.modelNumber)
        if (!valid || !state.controlSessionAvailable || !active ||
            !controls.setAncMode(state.connection, request.mode)
        ) {
            Log.w(TAG, "MiLink ANC command rejected: valid=$valid, " +
                "controlSessionAvailable=${state.controlSessionAvailable}")
            publishState("ANC command rejected")
        } else {
            Log.i(TAG, "MiLink ANC command accepted: mode=${request.mode}")
        }
    }

    private fun setSpatialAudioMode(request: MiLinkBridgeRequest) {
        val state = stateSource.readState()
        val available = capability
        val valid = authenticated(request, state) &&
            MiLinkSpatialAudioModeMapper.isSelectableApplePodsMode(request.mode) &&
            available.checked && available.available && spatialAudioEnabled()
        if (!valid || !state.controlSessionAvailable || !active) {
            publishState("spatial audio command rejected")
            return
        }
        val mode = when (request.mode) {
            MiLinkSpatialAudioModeMapper.APPLEPODS_FIXED -> SpatialAudioMode.FIXED
            MiLinkSpatialAudioModeMapper.APPLEPODS_HEAD_TRACKED -> SpatialAudioMode.HEAD_TRACKED
            else -> SpatialAudioMode.OFF
        }
        when (controls.setSpatialAudioMode(state.connection, mode)) {
            SpatialAudioChange.REJECTED -> publishState("spatial audio command rejected")
            SpatialAudioChange.UNCHANGED -> publishState("spatial audio command unchanged")
            SpatialAudioChange.CHANGED -> Unit // The existing preference listener publishes it.
        }
    }

    fun publishState(reason: String) {
        if (!active) return
        val state = stateSource.readState()
        if (state.address.isBlank()) return
        synchronized(publicationLock) {
            if (!active) return
            val available = capability
            transport.sendState(stateExtras(
                state, available.checked && available.available && spatialAudioEnabled(), token(), reason,
            ))
        }
        Log.d(TAG, "MiLink bridge state sent: $reason")
    }

    /** Reloads the shared capability snapshot after settings change. */
    fun refreshSpatialAudioCapability(reason: String, force: Boolean = true) {
        synchronized(publicationLock) {
            if (!active || (!force && capabilityJob?.isActive == true)) return
            val generation = ++capabilityGeneration
            capabilityJob?.cancel()
            capability = Capability()
            capabilityJob = scope.launch(ioDispatcher) {
                val result = querySpatialAudio()
                coroutineContext.ensureActive()
                synchronized(publicationLock) {
                    if (!active || generation != capabilityGeneration) return@launch
                    capability = Capability(
                        checked = true,
                        available = MiLinkSpatialAudioAvailability.isPanelAvailable(
                            true, result.spatializerAvailable, result.helperAvailable, result.error,
                        ),
                    )
                }
                Log.i(TAG, "MiLink spatial capability for '$reason': " +
                    "available=${result.spatializerAvailable}, " +
                    "helper=${result.helperAvailable}, error=${result.error}")
                withContext(mainDispatcher) {
                    if (generation == capabilityGeneration) {
                        publishState("spatial audio capability checked")
                    }
                }
            }
        }
    }

    override fun close() {
        synchronized(publicationLock) {
            if (closed) return
            closed = true
            active = false
        }
        try {
            transport.unregisterReceiver()
        } catch (error: Exception) {
            // Receiver cleanup must not prevent the Service from releasing its other resources.
            Log.w(TAG, "Unable to unregister MiLink bridge receiver", error)
        } finally {
            scope.cancel()
        }
    }

    companion object {
        private const val TAG = "MiLinkAirPodsBridge"

        internal fun stateExtras(
            state: MiLinkAirPodsState,
            spatialAudioAvailable: Boolean,
            token: String,
            reason: String,
        ): Map<String, Any> {
            fun battery(component: Int) = state.batteries.firstOrNull { it.component == component }
            fun level(value: Battery?): Int =
                if (value == null || value.status == BatteryStatus.DISCONNECTED) -1
                else value.level.coerceIn(0, 100)
            fun charging(value: Battery?): Boolean =
                value?.status == BatteryStatus.CHARGING ||
                    value?.status == BatteryStatus.OPTIMIZED_CHARGING
            val left = battery(BatteryComponent.HEADPHONES)?.takeIf { it.level in 0..100 }
                ?: battery(BatteryComponent.LEFT)
            val right = battery(BatteryComponent.RIGHT)
            val case = battery(BatteryComponent.CASE)
            return with(MiLinkAirPodsBridgeContract) {
                mapOf(
                    EXTRA_PROTOCOL_VERSION to PROTOCOL_VERSION,
                    EXTRA_TOKEN to token,
                    EXTRA_ADDRESS to state.address,
                    EXTRA_NAME to state.name,
                    EXTRA_MODEL_NUMBER to state.modelNumber,
                    EXTRA_CONNECTED to state.controlSessionAvailable,
                    EXTRA_ANC_MODE to state.ancMode,
                    EXTRA_STATE_REASON to reason,
                    EXTRA_SPATIAL_AUDIO_MODE to when (state.spatialAudioMode) {
                        SpatialAudioMode.OFF -> MiLinkSpatialAudioModeMapper.APPLEPODS_OFF
                        SpatialAudioMode.FIXED -> MiLinkSpatialAudioModeMapper.APPLEPODS_FIXED
                        SpatialAudioMode.HEAD_TRACKED -> MiLinkSpatialAudioModeMapper.APPLEPODS_HEAD_TRACKED
                    },
                    EXTRA_SPATIAL_AUDIO_AVAILABLE to spatialAudioAvailable,
                    EXTRA_LEFT_BATTERY to level(left),
                    EXTRA_RIGHT_BATTERY to level(right),
                    EXTRA_CASE_BATTERY to level(case),
                    EXTRA_LEFT_CHARGING to charging(left),
                    EXTRA_RIGHT_CHARGING to charging(right),
                    EXTRA_CASE_CHARGING to charging(case),
                )
            }
        }
    }
}
