/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.github.n0rthisle.applepods.presentation.viewmodel

import android.annotation.SuppressLint
import android.Manifest
import android.bluetooth.BluetoothManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import io.github.n0rthisle.applepods.bluetooth.AACPManager
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.ControlCommandIdentifiers
import io.github.n0rthisle.applepods.bluetooth.ATTCCCDHandles
import io.github.n0rthisle.applepods.bluetooth.ATTHandles
import io.github.n0rthisle.applepods.data.acceptsSettings
import io.github.n0rthisle.applepods.bluetooth.AttSettingsState
import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.data.AirPodsInstance
import io.github.n0rthisle.applepods.data.AirPodsModels
import io.github.n0rthisle.applepods.data.AirPodsNotifications
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.data.ControlCommandRepository
import io.github.n0rthisle.applepods.data.CustomEq
import io.github.n0rthisle.applepods.data.NoiseControlMode
import io.github.n0rthisle.applepods.utils.HeadTracking
import io.github.n0rthisle.applepods.data.StemAction
import io.github.n0rthisle.applepods.data.XposedRemotePrefProvider
import io.github.n0rthisle.applepods.services.AirPodsService

internal val EMPTY_BYTE_ARRAY = byteArrayOf()
internal val EMPTY_FLOAT_ARRAY = floatArrayOf()

@Suppress("ArrayInDataClass")
data class AirPodsUiState(
    val deviceName: String = "AirPods",

    val isLocallyConnected: Boolean = false,
    val connectionGeneration: Long = 0,
    val connectionRequested: Boolean = false,
    val connectionFeedback: String? = null,
    val hasBluetoothPermission: Boolean = false,
    val hasSavedDevice: Boolean = false,

    val instance: AirPodsInstance? = null,
    val capabilities: Set<Capability> = emptySet(),

    val controlStates: Map<ControlCommandIdentifiers, ByteArray> = emptyMap(),
    val confirmedControlStates: Map<ControlCommandIdentifiers, ByteArray> = emptyMap(),
    val hasSavedControlSnapshot: Boolean = false,
    val controlDeviceAddress: String? = null,
    val offListeningMode: Boolean = true,

    val battery: List<Battery> = emptyList(),
    val ancMode: Int = 3,

    val modelName: String = "",
    val actualModel: String = "",
    val serialNumbers: List<String> = emptyList(),
    val version1: String = "",
    val version2: String = "",
    val version3: String = "",

    val headTrackingActive: Boolean = false,
    val headGesturesEnabled: Boolean = true,

    val eqData: FloatArray = EMPTY_FLOAT_ARRAY,

    val automaticEarDetectionEnabled: Boolean = true,
    val automaticConnectionEnabled: Boolean = true,

    val leftAction: StemAction = StemAction.CYCLE_NOISE_CONTROL_MODES,
    val rightAction: StemAction = StemAction.CYCLE_NOISE_CONTROL_MODES,

    val savedAtt: Map<ATTHandles, ByteArray> = emptyMap(),
    val loudSoundReductionEnabled: Boolean = false,
    val loudSoundReductionKnown: Boolean = false,
    val transparencyData: ByteArray = EMPTY_BYTE_ARRAY,
    val hearingAidData: ByteArray = EMPTY_BYTE_ARRAY,

    val vendorIdHook: Boolean = false,
    val attSettingsState: AttSettingsState = AttSettingsState.DISCONNECTED,

    val dynamicEndOfCharge: Boolean = false,

    val heartRateEnabled: Boolean = false,
    val heartRateStreaming: Boolean = false,
    val heartRateBpm: Int? = null,

    val connectionSuccessful: Boolean = false,

    val customEq: CustomEq = CustomEq(1, 50, 50, 50) // disabled
) {
    val allowsOffMode: Boolean
        get() = if (Capability.OVER_EAR in capabilities && Capability.ADAPTIVE_AUDIO !in capabilities) true
            else controlStates[ControlCommandIdentifiers.ALLOW_OFF_OPTION]?.firstOrNull()
                ?.let { it == 1.toByte() } ?: offListeningMode

    val initialControlsReady: Boolean
        get() = areInitialControlsReady(instance != null, capabilities, controlStates)

    val initialControlsConfirmed: Boolean
        get() = areInitialControlsReady(instance != null, capabilities, confirmedControlStates)
}

class AirPodsViewModel(
) : ViewModel() {
    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var appContext: Context
    private lateinit var service: AirPodsService
    private lateinit var controlRepo: ControlCommandRepository

    var isReady by mutableStateOf(false)
        private set

    fun init(service: AirPodsService, controlRepo: ControlCommandRepository, sharedPreferences: SharedPreferences, appContext: Context) {
        if (::service.isInitialized && this.service === service && isReady) {
            loadCurrentStatus()
            return
        }
        clearObservers()
        isReady = false
        this.service = service
        this.controlRepo = controlRepo
        this.sharedPreferences = sharedPreferences
        this.appContext = appContext

        observeBroadcasts()
        loadInitialState()
        observeAppleDeviceEmulation()
        observeAACP()
        observeATT()
        observeSharedPreferences()
        observeHeartRate()
        observeConnectionState()
        isReady = true
    }

    private fun loadInitialState() {
        val name = sharedPreferences.getString("name", "AirPods Pro")!!
        val instance = resolveInstance()
        val granted = appContext.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            appContext.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        val snapshot = service.aacpConnectionState.value
        val controls = service.getControlsForCurrentSession()
        val savedAtt = if (snapshot.connected && controls.connection == snapshot) {
            service.savedAttSettings(snapshot)
        } else null
        val battery = service.getBatteryForCurrentSession().takeIf {
            val current = service.aacpConnectionState.value
            snapshot.connected && current.connected && current.generation == snapshot.generation
        }.orEmpty()
        val customEq = service.aacpManager.customEq

        _uiState.update { state ->
            var next = state
                .copy(
                    deviceName = name,
                    hasBluetoothPermission = granted,
                    customEq = customEq,
                )
                .withInstance(instance)
                .withSharedPreferences(sharedPreferences)
            if (controls.connection == snapshot && service.aacpConnectionState.value == snapshot) {
                next = next.withSessionControls(controls).copy(
                    savedAtt = savedAtt ?: next.savedAtt,
                    connectionRequested = next.connectionRequested && !snapshot.connected,
                    connectionFeedback = next.connectionFeedback.takeUnless { snapshot.connected },
                    battery = battery,
                )
                if (snapshot.connected) {
                    fun current(handle: ATTHandles) = service.attManager.getCachedCharacteristic(handle)
                        ?.takeIf(handle::acceptsSettings) ?: EMPTY_BYTE_ARRAY
                    val loudSoundReduction = current(ATTHandles.LOUD_SOUND_REDUCTION)
                    next = next.copy(
                        loudSoundReductionEnabled = loudSoundReduction.isNotEmpty() && loudSoundReduction[0].toInt() == 1,
                        loudSoundReductionKnown = loudSoundReduction.isNotEmpty(),
                        transparencyData = current(ATTHandles.TRANSPARENCY),
                        hearingAidData = current(ATTHandles.HEARING_AID),
                    )
                }
            }
            next
        }
        logConnectionUiState()
    }

    private val _uiState = MutableStateFlow(AirPodsUiState())

    val uiState: StateFlow<AirPodsUiState> = _uiState

    val secondaryFeatures by lazy { SecondaryFeatureControls(this, viewModelScope) }
    val acceleration = HeadTracking.acceleration
    private var connectionRequestJob: Job? = null

    /** Release UI subscriptions when the Activity no longer owns its service binding. */
    fun onServiceUnavailable() {
        secondaryFeatures.cancelPendingOperations()
        clearObservers()
        isReady = false
        _uiState.update { it.withUiConnection(false, it.connectionGeneration).copy(
            connectionRequested = false,
            headTrackingActive = false,
        ) }
    }

    fun refreshUiAccess(context: Context) {
        val granted = context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED &&
            context.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED
        val savedDevice = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
            .getString("mac_address", "").orEmpty().isNotBlank()
        _uiState.update { it.copy(hasBluetoothPermission = granted, hasSavedDevice = savedDevice) }
    }

    private fun canSendToEarbuds(): Boolean {
        if (!isReady || !::service.isInitialized) return false
        val state = _uiState.value
        val connection = service.aacpConnectionState.value
        return state.isLocallyConnected && connection.connected &&
            state.connectionGeneration == connection.generation &&
            !state.controlDeviceAddress.isNullOrBlank() &&
            state.controlDeviceAddress.equals(connection.deviceAddress, ignoreCase = true)
    }

    fun onHomeVisible(context: Context) {
        if (isReady) loadCurrentStatus() else refreshUiAccess(context)
    }

    suspend fun testHeadGestures(): Boolean? {
        if (!isReady || !_uiState.value.isLocallyConnected) return null
        return withTimeoutOrNull(15_000) { service.testHeadGestures() }
    }

    fun setNoiseControlMode(mode: NoiseControlMode) {
        if (Capability.LISTENING_MODE !in _uiState.value.capabilities) return
        if (mode == NoiseControlMode.ADAPTIVE && Capability.ADAPTIVE_AUDIO !in _uiState.value.capabilities) return
        if (mode == NoiseControlMode.OFF && !_uiState.value.allowsOffMode) return
        setControlCommandInt(ControlCommandIdentifiers.LISTENING_MODE, mode.ordinal + 1)
    }

    fun setPersonalizedVolumeEnabled(enabled: Boolean) =
        setControlCommandBoolean(ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG, enabled)

    fun setConversationAwarenessEnabled(enabled: Boolean) =
        setControlCommandBoolean(ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG, enabled)

    fun setSleepDetectionEnabled(enabled: Boolean) =
        setControlCommandBoolean(ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG, enabled)


    private val listeners =
        mutableMapOf<ControlCommandIdentifiers, AACPManager.ControlCommandListener>()

    private val xposedRemotePref = XposedRemotePrefProvider.create()

    private lateinit var broadcastReceiver: BroadcastReceiver
    private var preferenceListener: SharedPreferences.OnSharedPreferenceChangeListener? = null
    private var connectionObservationJob: Job? = null
    private var heartRateObservationJob: Job? = null
    private var attObservationJob: Job? = null
    private var attStateObservationJob: Job? = null
    private var attSettingsReleaseJob: Job? = null
    private val attWrites = ConcurrentHashMap.newKeySet<Job>()
    private var appleDeviceEmulationObservationJob: Job? = null
    private val listeningModeLock = Any()
    private var listeningModeRequestId = 0L
    private var pendingListeningMode: PendingListeningMode? = null
    private var pendingListeningModeTimeoutJob: Job? = null
    private var loggedConnectionUiState = false to false

//    private val _cameraAction = MutableStateFlow(
//        sharedPreferences.getString("camera_action", null)
//            ?.let { value -> AACPManager.Companion.StemPressType.entries.find { it.name == value } })
//
//    val cameraAction: StateFlow<AACPManager.Companion.StemPressType?> = _cameraAction
//
//    fun setCameraAction(action: AACPManager.Companion.StemPressType?) {
//        sharedPreferences.edit {
//            if (action == null) remove("camera_action")
//            else putString("camera_action", action.name)
//        }
//        _cameraAction.value = action
//    }

    private val equalizerWrites = Dispatchers.IO.limitedParallelism(1)
    private var pendingEqWrite: Job? = null

    fun setCustomEq(low: Int, mid: Int, high: Int) {
        val eq = _uiState.value.customEq
        if (eq.isEnabled()) writeEqualizer(eq.copy(low = low, mid = mid, high = high))
    }

    fun setCustomEqEnabled(enabled: Boolean) {
        writeEqualizer(_uiState.value.customEq.copy(state = if (enabled) 2 else 1))
    }

    private fun writeEqualizer(eq: CustomEq) {
        if (!canSendToEarbuds()) return
        val target = service
        val generation = _uiState.value.connectionGeneration
        _uiState.update { it.copy(customEq = eq) }
        // Each packet contains all three bands and the mode. Skip superseded queued writes.
        pendingEqWrite?.cancel()
        pendingEqWrite = viewModelScope.launch(equalizerWrites) {
            if (service === target) target.sendEqualizer(generation, eq)
        }
    }

    override fun onCleared() {
        clearObservers()
    }

    private fun clearObservers() {
        connectionRequestJob?.cancel()
        connectionRequestJob = null
        connectionObservationJob?.cancel()
        heartRateObservationJob?.cancel()
        attObservationJob?.cancel()
        attStateObservationJob?.cancel()
        attStateObservationJob = null
        attSettingsReleaseJob?.cancel()
        attSettingsReleaseJob = null
        appleDeviceEmulationObservationJob?.cancel()
        appleDeviceEmulationObservationJob = null
        clearPendingListeningMode()
        if (::controlRepo.isInitialized) {
            listeners.forEach { (id, listener) -> controlRepo.remove(id, listener) }
        }
        listeners.clear()
        if (::service.isInitialized) {
            service.aacpManager.customEqCallback = null
            service.attManager.setOnNotificationReceived(null)
            service.requestVendorAttSettings(false)
        }
        if (::appContext.isInitialized && ::broadcastReceiver.isInitialized) {
            runCatching { appContext.unregisterReceiver(broadcastReceiver) }
        }
        if (::sharedPreferences.isInitialized) {
            preferenceListener?.let(sharedPreferences::unregisterOnSharedPreferenceChangeListener)
        }
        preferenceListener = null
    }

    private fun loadName() {
        val name = sharedPreferences.getString("name", "AirPods Pro")!!
        _uiState.update { it.copy(deviceName = name) }
    }

    private fun observeSharedPreferences() {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                "name" -> loadName()
                "off_listening_mode", "automatic_ear_detection", "automatic_connection_ctrl_cmd",
                "head_gestures", "left_long_press_action", "right_long_press_action",
                "dynamic_end_of_charge" -> loadSharedPreferences()
            }
        }
        preferenceListener = listener
        sharedPreferences.registerOnSharedPreferenceChangeListener(listener)
    }

    private fun observeAppleDeviceEmulation() {
        appleDeviceEmulationObservationJob = viewModelScope.launch {
            xposedRemotePref.observeBoolean("vendor_id_hook", false)
                .flowOn(Dispatchers.IO)
                .collect { enabled ->
                    _uiState.update { it.copy(vendorIdHook = enabled) }
                }
        }
    }

    private fun observeBroadcasts() {
        broadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                val action = intent?.action ?: return
                when (action) {
                    AirPodsNotifications.AIRPODS_L2CAP_CONNECTED -> {
                        loadCurrentStatus()
                    }

                    AirPodsNotifications.AIRPODS_DISCONNECTED -> {
                        loadCurrentStatus()
                    }

                    AirPodsNotifications.BATTERY_DATA -> {
                        val snapshot = service.aacpConnectionState.value
                        val fresh = intent.getBooleanExtra(AirPodsNotifications.EXTRA_BATTERY_FRESH_SAMPLE, false)
                        val generation = intent.getLongExtra(AirPodsNotifications.EXTRA_CONNECTION_GENERATION, Long.MIN_VALUE)
                        if (!acceptBatterySample(snapshot.connected, snapshot.generation, fresh, generation)) return
                        val samples = intent.getParcelableArrayListExtra("data", Battery::class.java).orEmpty()
                        applyConnectionSnapshot(snapshot)
                        _uiState.update { it.copy(battery = samples) }
                    }

                    AirPodsNotifications.EQ_DATA -> {
                        val data = intent.getFloatArrayExtra("eqData") ?: EMPTY_FLOAT_ARRAY

                        _uiState.update {
                            it.copy(eqData = data)
                        }
                    }

                    AirPodsNotifications.AIRPODS_INFORMATION_UPDATED -> {
                        loadInstance()
                    }
                }
            }
        }

        val filter = IntentFilter().apply {
            addAction(AirPodsNotifications.AIRPODS_CONNECTED)
            addAction(AirPodsNotifications.AIRPODS_DISCONNECTED)
            addAction(AirPodsNotifications.BATTERY_DATA)
            addAction(AirPodsNotifications.EQ_DATA)
            addAction(AirPodsNotifications.AIRPODS_INFORMATION_UPDATED)
        }

        appContext.registerReceiver(
            broadcastReceiver, filter, Context.RECEIVER_NOT_EXPORTED
        )
    }

    private fun clearPendingListeningMode() {
        synchronized(listeningModeLock) {
            pendingListeningMode = null
            pendingListeningModeTimeoutJob?.cancel()
            pendingListeningModeTimeoutJob = null
        }
    }

    fun setControlCommandValue(
        identifier: ControlCommandIdentifiers, value: ByteArray
    ) {
        if (!canSendToEarbuds()) return
        if (identifier == ControlCommandIdentifiers.LISTENING_MODE) {
            setListeningModeOptimistically(value)
            return
        }
        controlRepo.setValue(identifier, value)
        _uiState.update {
            it.copy(
                controlStates = it.controlStates + (identifier to value)
            )
        }
    }

    private fun setListeningModeOptimistically(value: ByteArray) {
        val targetMode = value.firstOrNull()?.toInt()?.and(0xFF) ?: return
        val connection = service.aacpConnectionState.value
        val payload = byteArrayOf(targetMode.toByte())
        val currentState = _uiState.value
        val displayedMode = currentState.controlStates[ControlCommandIdentifiers.LISTENING_MODE]
            ?.firstOrNull()?.toInt()?.and(0xFF)
        val confirmedMode = currentState.confirmedControlStates[ControlCommandIdentifiers.LISTENING_MODE]
            ?.firstOrNull()?.toInt()?.and(0xFF)
        val createdPending = synchronized(listeningModeLock) {
            val now = SystemClock.uptimeMillis()
            val active = ListeningModeSelection.activeForSnapshot(pendingListeningMode, connection, now)
            if (active == null && confirmedMode == targetMode) {
                null
            } else {
                val requestId = ++listeningModeRequestId
                val next = ListeningModeSelection.select(
                    active,
                    requestId,
                    connection,
                    targetMode,
                    displayedMode,
                    now,
                ) ?: return
                pendingListeningMode = next
                pendingListeningModeTimeoutJob?.cancel()
                pendingListeningModeTimeoutJob = null
                next
            }
        }
        if (createdPending == null) {
            controlRepo.setValue(ControlCommandIdentifiers.LISTENING_MODE, payload)
            return
        }
        _uiState.update { state ->
            if (!createdPending.matchesSession(service.aacpConnectionState.value)) return@update state
            state.copy(
                controlStates = state.controlStates + (ControlCommandIdentifiers.LISTENING_MODE to payload.copyOf()),
                ancMode = targetMode,
            )
        }
        val sent = controlRepo.setValue(ControlCommandIdentifiers.LISTENING_MODE, payload)
        if (!sent) {
            val failedPending = synchronized(listeningModeLock) {
                val current = pendingListeningMode
                if (current?.requestId == createdPending.requestId) {
                    pendingListeningMode = null
                    pendingListeningModeTimeoutJob?.cancel()
                    pendingListeningModeTimeoutJob = null
                    current
                } else null
            }
            if (failedPending != null) {
                applyConnectionSnapshot(
                    service.aacpConnectionState.value,
                    clearRetainedListeningMode = true,
                    revertListeningMode = failedPending.fallbackMode,
                )
            }
            return
        }
        val observedService = service
        synchronized(listeningModeLock) {
            if (pendingListeningMode?.requestId == createdPending.requestId) {
                pendingListeningModeTimeoutJob = viewModelScope.launch {
                    delay(ListeningModeSelection.TIMEOUT_MS)
                    val expired = synchronized(listeningModeLock) {
                        val current = pendingListeningMode
                        if (current?.requestId == createdPending.requestId) {
                            pendingListeningMode = null
                            pendingListeningModeTimeoutJob = null
                            current
                        } else null
                    }
                    if (expired != null && isReady && ::service.isInitialized && service === observedService) {
                        Log.w("AirPodsUiState", "Listening mode switch timed out; restoring reported mode")
                        applyConnectionSnapshot(
                            observedService.aacpConnectionState.value,
                            clearRetainedListeningMode = true,
                            revertListeningMode = expired.fallbackMode,
                        )
                    }
                }
            }
        }
    }

    fun setControlCommandBoolean(
        identifier: ControlCommandIdentifiers, enabled: Boolean
    ) {
        setControlCommandValue(
            identifier, if (enabled) byteArrayOf(0x01) else byteArrayOf(0x02)
        )
    }

    fun setControlCommandInt(
        identifier: ControlCommandIdentifiers, value: Int
    ) {
        setControlCommandValue(identifier, byteArrayOf(value.toByte()))
    }

    fun setControlCommandByte(
        identifier: ControlCommandIdentifiers, value: Byte
    ) {
        setControlCommandValue(identifier, byteArrayOf(value))
    }

    fun observeControl(identifier: ControlCommandIdentifiers) {
        val observedService = service
        val listener = controlRepo.observeWithConfirmation(identifier) { value, confirmedByAirPods ->
            if (service !== observedService) return@observeWithConfirmation
            val snapshot = service.aacpConnectionState.value
            if (!snapshot.connected) return@observeWithConfirmation
            var settledListeningMode = false
            if (identifier == ControlCommandIdentifiers.LISTENING_MODE) {
                if (!confirmedByAirPods) return@observeWithConfirmation
                val reportedMode = value.firstOrNull()?.toInt()?.and(0xFF) ?: return@observeWithConfirmation
                settledListeningMode = synchronized(listeningModeLock) {
                    val before = pendingListeningMode
                    val after = ListeningModeSelection.onConfirmedReport(
                        before,
                        snapshot,
                        reportedMode,
                        SystemClock.uptimeMillis(),
                    )
                    pendingListeningMode = after
                    if (before != null && after == null) {
                        pendingListeningModeTimeoutJob?.cancel()
                        pendingListeningModeTimeoutJob = null
                        true
                    } else false
                }
                if (settledListeningMode) {
                    Log.d("AirPodsUiState", "Listening mode settled by AirPods: mode=$reportedMode")
                }
            }
            applyConnectionSnapshot(
                snapshot,
                mapOf(identifier to value.copyOf()),
                clearRetainedListeningMode = settledListeningMode,
            )
        }

        listeners[identifier] = listener
    }

    // I'm lazy, sorry.
    fun observeAACP() {
        val identifiersList = listOf(
            ControlCommandIdentifiers.MIC_MODE,
            ControlCommandIdentifiers.DOUBLE_CLICK_INTERVAL,
            ControlCommandIdentifiers.CLICK_HOLD_INTERVAL,
            ControlCommandIdentifiers.LISTENING_MODE_CONFIGS,
            ControlCommandIdentifiers.ONE_BUD_ANC_MODE,
            ControlCommandIdentifiers.LISTENING_MODE,
            ControlCommandIdentifiers.AUTO_ANSWER_MODE,
            ControlCommandIdentifiers.CHIME_VOLUME,
            ControlCommandIdentifiers.VOLUME_SWIPE_INTERVAL,
            ControlCommandIdentifiers.CALL_MANAGEMENT_CONFIG,
            ControlCommandIdentifiers.VOLUME_SWIPE_MODE,
            ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG,
            ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG,
            ControlCommandIdentifiers.HEARING_AID,
            ControlCommandIdentifiers.AUTO_ANC_STRENGTH,
            ControlCommandIdentifiers.HPS_GAIN_SWIPE,
            ControlCommandIdentifiers.HEARING_ASSIST_CONFIG,
            ControlCommandIdentifiers.ALLOW_OFF_OPTION,
            ControlCommandIdentifiers.STEM_CONFIG,
            ControlCommandIdentifiers.SLEEP_DETECTION_CONFIG,
            ControlCommandIdentifiers.ALLOW_AUTO_CONNECT,
            ControlCommandIdentifiers.EAR_DETECTION_CONFIG,
            ControlCommandIdentifiers.AUTOMATIC_CONNECTION_CONFIG,
            ControlCommandIdentifiers.OWNS_CONNECTION,
            ControlCommandIdentifiers.PPE_TOGGLE_CONFIG,
            ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE
        )
        for (identifier in identifiersList) {
            observeControl(identifier)
        }
        service.aacpManager.customEqCallback = { customEq ->
            _uiState.update { it.copy(customEq = customEq) }
        }
    }

    fun loadCurrentStatus() {
        if (!::service.isInitialized) return
        refreshBluetoothPermission()
        applyConnectionSnapshot(service.aacpConnectionState.value)
    }

    private fun refreshBluetoothPermission() {
        if (::appContext.isInitialized) refreshUiAccess(appContext)
    }

    private fun observeConnectionState() {
        val observedService = service
        connectionObservationJob = viewModelScope.launch {
            observedService.aacpConnectionState.collect { snapshot ->
                if (service === observedService) applyConnectionSnapshot(snapshot)
            }
        }
    }

    private fun applyConnectionSnapshot(
        snapshot: AacpConnectionSnapshot,
        incoming: Map<ControlCommandIdentifiers, ByteArray> = emptyMap(),
        clearRetainedListeningMode: Boolean = false,
        revertListeningMode: Int? = null,
    ) {
        val controls = service.getControlsForCurrentSession()
        if (controls.connection != snapshot) return
        val previous = _uiState.value
        val savedAtt = if (snapshot.connected && (!previous.isLocallyConnected ||
            snapshot.generation != previous.connectionGeneration ||
            !snapshot.deviceAddress.equals(previous.controlDeviceAddress, ignoreCase = true))
        ) service.savedAttSettings(snapshot) else null
        val (activePending, expiredPending) = synchronized(listeningModeLock) {
            val current = pendingListeningMode
            val active = ListeningModeSelection.activeForSnapshot(
                current,
                snapshot,
                SystemClock.uptimeMillis(),
            )
            if (current != null && active == null) {
                pendingListeningMode = null
                pendingListeningModeTimeoutJob?.cancel()
                pendingListeningModeTimeoutJob = null
                null to current
            } else {
                active to null
            }
        }
        val effectiveClearRetained = clearRetainedListeningMode || expiredPending != null
        val effectiveRevertMode = revertListeningMode ?: expiredPending?.fallbackMode
        val battery = service.getBatteryForCurrentSession().takeIf {
            val current = service.aacpConnectionState.value
            snapshot.connected && current.connected && current.generation == snapshot.generation
        }.orEmpty()
        val instance = if (snapshot.connected) resolveInstance() else null
        _uiState.update { state ->
            if (service.aacpConnectionState.value != snapshot) return@update state
            val merged = state.withSessionControls(
                controls.copy(currentControls = controls.currentControls + incoming),
                pendingListeningMode = activePending,
                clearRetainedListeningMode = effectiveClearRetained,
                revertListeningMode = effectiveRevertMode,
            )
            val updated = merged.copy(
                savedAtt = savedAtt ?: merged.savedAtt,
                connectionRequested = state.connectionRequested && !snapshot.connected,
                connectionFeedback = state.connectionFeedback.takeUnless { snapshot.connected },
                battery = battery,
            )
            if (snapshot.connected) updated.withInstance(instance) else updated
        }
        logConnectionUiState()
    }

    @Synchronized
    private fun logConnectionUiState() {
        val state = _uiState.value
        val current = state.isLocallyConnected to state.initialControlsReady
        if (current == loggedConnectionUiState) return
        loggedConnectionUiState = current
        val connection = service.aacpConnectionState.value
        val personalizedVolume = state.controlStates[ControlCommandIdentifiers.ADAPTIVE_VOLUME_CONFIG]
            ?.firstOrNull()?.toInt()?.and(0xFF)?.toString() ?: "unknown"
        Log.i("AirPodsUiState", "generation=${connection.generation} connected=${current.first} " +
            "controlsReady=${current.second} personalizedVolume=$personalizedVolume")
    }

    private fun loadSharedPreferences() {
        _uiState.update { it.withSharedPreferences(sharedPreferences) }
    }

    private fun AirPodsUiState.withSharedPreferences(prefs: SharedPreferences): AirPodsUiState {
        val offListeningModeEnabled = prefs.getBoolean("off_listening_mode", true)
        val automaticEarDetectionEnabled =
            prefs.getBoolean("automatic_ear_detection", true)
        val automaticConnectionEnabled =
            prefs.getBoolean("automatic_connection_ctrl_cmd", true)
        val headGesturesEnabled = prefs.getBoolean("head_gestures", true)
        val leftAction = StemAction.valueOf(
            prefs.getString(
                "left_long_press_action",
                "CYCLE_NOISE_CONTROL_MODES"
            ) ?: "CYCLE_NOISE_CONTROL_MODES"
        )
        val rightAction = StemAction.valueOf(
            prefs.getString(
                "right_long_press_action",
                "CYCLE_NOISE_CONTROL_MODES"
            ) ?: "CYCLE_NOISE_CONTROL_MODES"
        )
        val dynamicEndOfCharge = prefs.getBoolean("dynamic_end_of_charge", false)
        val connectionSuccessful = prefs.getBoolean("connection_successful", false)
        return copy(
            offListeningMode = offListeningModeEnabled,
            automaticEarDetectionEnabled = automaticEarDetectionEnabled,
            automaticConnectionEnabled = automaticConnectionEnabled,
            headGesturesEnabled = headGesturesEnabled,
            leftAction = leftAction,
            rightAction = rightAction,
            dynamicEndOfCharge = dynamicEndOfCharge,
            connectionSuccessful = connectionSuccessful,
            hasSavedDevice = prefs.getString("mac_address", "").orEmpty().isNotBlank(),
        )
    }

    fun setOffListeningMode(enabled: Boolean) {
        if (!canSendToEarbuds()) return
        sharedPreferences.edit { putBoolean("off_listening_mode", enabled) }
        setControlCommandBoolean(ControlCommandIdentifiers.ALLOW_OFF_OPTION, enabled)
        _uiState.update {
            it.copy(offListeningMode = enabled)
        }
    }

    fun setHeadGesturesEnabled(enabled: Boolean) {
        if (!::sharedPreferences.isInitialized) return
        sharedPreferences.edit { putBoolean("head_gestures", enabled) }
        _uiState.update {
            it.copy(headGesturesEnabled = enabled)
        }
    }

    fun setDynamicEndOfCharge(enabled: Boolean) {
        if (!canSendToEarbuds()) return
        service.aacpManager.sendControlCommand(ControlCommandIdentifiers.DYNAMIC_END_OF_CHARGE.value, enabled)
        sharedPreferences.edit { putBoolean("dynamic_end_of_charge", enabled) }
        _uiState.update {
            it.copy(dynamicEndOfCharge = enabled)
        }
    }

    private fun resolveInstance(): AirPodsInstance? {
        service.airpodsInstance?.let { return it }
        // Model capabilities are stable across reconnects; do not temporarily impersonate Pro 2.
        val savedAddress = sharedPreferences.getString("mac_address", "").orEmpty()
        val currentAddress = service.device?.address ?: service.macAddress
        val modelAddress = sharedPreferences.getString("airpods_model_address", savedAddress).orEmpty()
        val canUseSavedModel = currentAddress.isNotBlank() &&
            currentAddress.equals(modelAddress, ignoreCase = true)
        val savedModelNumber = if (canUseSavedModel) {
            sharedPreferences.getString("airpods_model_number", "").orEmpty()
        } else ""
        val savedModel = AirPodsModels.getModelByModelNumber(savedModelNumber)
        return savedModel?.let { model ->
            AirPodsInstance(
                name = sharedPreferences.getString("name", "AirPods").orEmpty(),
                model = model,
                actualModelNumber = savedModelNumber,
                serialNumber = sharedPreferences.getString("airpods_serial_number", null),
                leftSerialNumber = sharedPreferences.getString("airpods_left_serial_number", null),
                rightSerialNumber = sharedPreferences.getString("airpods_right_serial_number", null),
                version1 = sharedPreferences.getString("airpods_version1", null),
                version2 = sharedPreferences.getString("airpods_version2", null),
                version3 = sharedPreferences.getString("airpods_version3", null),
            )
        }
    }

    private fun AirPodsUiState.withInstance(instance: AirPodsInstance?): AirPodsUiState {
        if (this.instance == instance && this.capabilities == instance?.model?.capabilities.orEmpty()) return this
        return copy(
            capabilities = instance?.model?.capabilities.orEmpty(),
            instance = instance,
            modelName = instance?.model?.displayName.orEmpty(),
            actualModel = instance?.actualModelNumber.orEmpty(),
            serialNumbers = listOf(
                instance?.serialNumber.orEmpty(),
                instance?.leftSerialNumber.orEmpty(),
                instance?.rightSerialNumber.orEmpty()
            ),
            version1 = instance?.version1.orEmpty(),
            version2 = instance?.version2.orEmpty(),
            version3 = instance?.version3.orEmpty()
        )
    }

    private fun loadInstance() {
        val instance = resolveInstance()
        _uiState.update { it.withInstance(instance) }
        logConnectionUiState()
    }

    @SuppressLint("MissingPermission")
    fun reconnectFromSavedMac() {
        if (!isReady || !::service.isInitialized) return
        refreshBluetoothPermission()
        if (!_uiState.value.hasBluetoothPermission) {
            _uiState.update { it.copy(connectionFeedback = "请先允许附近设备权限。") }
            return
        }
        val adapter = appContext.getSystemService(BluetoothManager::class.java)?.adapter
        if (adapter == null || !adapter.isEnabled) {
            _uiState.update { it.copy(connectionFeedback = "请先在系统设置中开启蓝牙。") }
            return
        }
        if (service.macAddress.isBlank()) {
            _uiState.update { it.copy(connectionFeedback = "请先在系统蓝牙设置中配对 AirPods。") }
            return
        }
        connectionRequestJob?.cancel()
        _uiState.update {
            val prompt = if (Capability.OVER_EAR in it.capabilities || it.instance == null) {
                "请佩戴耳机。"
            } else "请打开充电盒或佩戴耳机。"
            it.copy(connectionRequested = true, connectionFeedback = "已向耳机请求连接，$prompt")
        }
        runCatching { service.reconnectFromSavedMac() }.onFailure {
            _uiState.update { it.copy(connectionRequested = false, connectionFeedback = "暂时无法请求连接，请检查蓝牙权限和配对状态。") }
            return
        }
        connectionRequestJob = viewModelScope.launch {
            delay(8_000)
            _uiState.update { state ->
                if (state.isLocallyConnected) state.copy(connectionRequested = false)
                else state.copy(connectionRequested = false, connectionFeedback = "暂未建立应用连接。请确认耳机可连接后重试，或查看连接帮助。")
            }
        }
    }

    fun setName(name: String) {
        if (!canSendToEarbuds()) return
        service.setName(name)
    }

    fun startHeadTracking() {
        if (!canSendToEarbuds()) return
        service.startHeadTracking()
        _uiState.update { it.copy(headTrackingActive = true) }
    }

    fun stopHeadTracking() {
        if (!canSendToEarbuds()) return
        service.stopHeadTracking()
        _uiState.update { it.copy(headTrackingActive = false) }
    }

    fun setHeartRateMonitoringEnabled(enabled: Boolean) {
        if (!canSendToEarbuds()) return
        service.setHeartRateMonitoringEnabled(enabled)
    }

    private fun observeHeartRate() {
        heartRateObservationJob = viewModelScope.launch {
            combine(
                service.heartRateProbeEnabled,
                service.heartRateProbeStreaming,
                service.heartRateSample
            ) { enabled, streaming, sample ->
                Triple(enabled, streaming, sample?.bpm)
            }.collect { (enabled, streaming, bpm) ->
                _uiState.update {
                    it.copy(
                        heartRateEnabled = enabled,
                        heartRateStreaming = streaming,
                        heartRateBpm = bpm
                    )
                }
            }
        }
    }

    internal fun setVendorAttSettingsVisible(visible: Boolean) {
        attSettingsReleaseJob?.cancel()
        attSettingsReleaseJob = null
        if (!isReady) return
        val boundService = service
        if (visible) {
            boundService.requestVendorAttSettings(true)
        } else {
            attSettingsReleaseJob = viewModelScope.launch {
                // Finish any edit the user made just before navigating back.
                secondaryFeatures.awaitPendingAttEdits()
                attWrites.toList().joinAll()
                boundService.requestVendorAttSettings(false)
            }
        }
    }

    fun setATTCharacteristicValue(handle: ATTHandles, value: ByteArray) {
        if (!canSendToEarbuds() || value.isEmpty() || !_uiState.value.vendorIdHook) return
        val operationService = service
        val operationGeneration = _uiState.value.connectionGeneration
        val outgoing = value.copyOf()
        val write = viewModelScope.launch(Dispatchers.IO, start = CoroutineStart.LAZY) {
            try {
                if (service === operationService && canSendToEarbuds() && _uiState.value.connectionGeneration == operationGeneration) {
                    val saved = operationService.attManager.writeCharacteristic(handle, outgoing)
                    if (service !== operationService || !canSendToEarbuds() ||
                        _uiState.value.connectionGeneration != operationGeneration) return@launch
                    if (saved) loadATT()
                    else viewModelScope.launch {
                        Toast.makeText(appContext, "未能保存耳机设置，请稍后重试。", Toast.LENGTH_SHORT).show()
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        attWrites.add(write)
        write.invokeOnCompletion { attWrites.remove(write) }
        write.start()
    }

    fun loadATT() {
        if (!_uiState.value.isLocallyConnected) return
        val observedService = service
        val generation = service.aacpConnectionState.value.generation
        // The transport owns discovery. Binding an Activity must never synchronously wait
        // for ATT responses, or turn a missing characteristic into repeated reads.
        fun current(handle: ATTHandles) = observedService.attManager.getCachedCharacteristic(handle)
            ?.takeIf(handle::acceptsSettings) ?: EMPTY_BYTE_ARRAY
        val loudSoundReduction = current(ATTHandles.LOUD_SOUND_REDUCTION)
        val loudSoundReductionEnabled = if (loudSoundReduction.isNotEmpty()) {
            loudSoundReduction[0].toInt() == 1
        } else false
        val hearingAidData = current(ATTHandles.HEARING_AID)
        val transparencyData = current(ATTHandles.TRANSPARENCY)
        _uiState.update {
            if (service !== observedService || !it.isLocallyConnected || it.connectionGeneration != generation ||
                observedService.aacpConnectionState.value.generation != generation || !observedService.aacpConnectionState.value.connected) it
            else it.copy(
                loudSoundReductionEnabled = loudSoundReductionEnabled,
                loudSoundReductionKnown = loudSoundReduction.isNotEmpty(),
                transparencyData = transparencyData,
                hearingAidData = hearingAidData
            )
        }
    }

    fun observeATT() {
        val observedService = service
        attStateObservationJob = viewModelScope.launch {
            observedService.attManager.settingsState.collect { status ->
                if (service !== observedService) return@collect
                val connection = observedService.aacpConnectionState.value
                val reset = status == AttSettingsState.DISCONNECTED || status == AttSettingsState.CONNECTING ||
                    status == AttSettingsState.UNAVAILABLE
                val cached = if (reset && connection.connected) observedService.savedAttSettings(connection) else emptyMap()
                _uiState.update { state ->
                    if (state.connectionGeneration != connection.generation) state
                    else if (reset) state.copy(
                        savedAtt = cached,
                        attSettingsState = status,
                        loudSoundReductionKnown = false,
                        loudSoundReductionEnabled = false,
                        hearingAidData = EMPTY_BYTE_ARRAY,
                        transparencyData = EMPTY_BYTE_ARRAY,
                    ) else state.copy(attSettingsState = status)
                }
                if (status == AttSettingsState.READY) loadATT()
            }
        }
        attObservationJob = viewModelScope.launch(Dispatchers.IO) {
            observedService.attManager.enableNotification(ATTCCCDHandles.HEARING_AID)
            observedService.attManager.enableNotification(ATTCCCDHandles.TRANSPARENCY)
        }
        observedService.attManager.setOnNotificationReceived { handle, value ->
            val snapshot = observedService.aacpConnectionState.value
            if (service !== observedService || !isReady || !snapshot.connected) return@setOnNotificationReceived
            val characteristic = ATTHandles.entries.firstOrNull { it.value.toByte() == handle }
            if (characteristic == null || !characteristic.acceptsSettings(value)) return@setOnNotificationReceived
            if (_uiState.value.connectionGeneration != snapshot.generation) applyConnectionSnapshot(snapshot)
            _uiState.update { state ->
                if (!state.isLocallyConnected || state.connectionGeneration != snapshot.generation ||
                    observedService.aacpConnectionState.value.generation != snapshot.generation || !observedService.aacpConnectionState.value.connected ||
                    !state.vendorIdHook || !observedService.attManager.isConnected) state
                else when (handle) {
                    ATTHandles.LOUD_SOUND_REDUCTION.value.toByte() -> state.copy(
                        loudSoundReductionEnabled = value.firstOrNull()?.toInt() == 1,
                        loudSoundReductionKnown = value.isNotEmpty(),
                    )
                    ATTHandles.HEARING_AID.value.toByte() -> state.copy(hearingAidData = value.copyOf())
                    ATTHandles.TRANSPARENCY.value.toByte() -> state.copy(transparencyData = value.copyOf())
                    else -> state
                }
            }
        }
    }

    private val microphoneWrites = Dispatchers.IO.limitedParallelism(1)

    internal fun setMicrophoneMode(mode: Int) {
        if (!canSendToEarbuds() || mode !in 0..2) return
        val target = service
        val generation = _uiState.value.connectionGeneration
        viewModelScope.launch {
            val sent = withContext(microphoneWrites) { target.sendMicrophoneChoice(generation, mode) }
            if (!sent && service === target && _uiState.value.connectionGeneration == generation) {
                Toast.makeText(appContext, "未能保存麦克风设置，请稍后重试。", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun requestControlReports() {
        if (!canSendToEarbuds()) return
        val operationService = service
        val generation = _uiState.value.connectionGeneration
        // This re-subscribes to reports. A MIC_MODE write, even with value zero,
        // changes the earbud's setting and must never be used as a read request.
        viewModelScope.launch(Dispatchers.IO) {
            if (service === operationService && canSendToEarbuds() &&
                _uiState.value.connectionGeneration == generation) {
                runCatching { operationService.aacpManager.sendNotificationRequest() }
                    .onFailure { android.util.Log.w("AirPodsViewModel", "Could not refresh control reports", it) }
            }
        }
    }

    fun setAutomaticEarDetectionEnabled(enabled: Boolean) {
        if (!canSendToEarbuds()) return
        sharedPreferences.edit { putBoolean("automatic_ear_detection", enabled) }
        setControlCommandBoolean(ControlCommandIdentifiers.EAR_DETECTION_CONFIG, enabled)
        _uiState.update {
            it.copy(
                automaticEarDetectionEnabled = enabled
            )
        }
    }

    fun setAutomaticConnectionEnabled(enabled: Boolean) {
        if (!canSendToEarbuds()) return
        sharedPreferences.edit { putBoolean("automatic_connection_ctrl_cmd", enabled) }
        setControlCommandBoolean(ControlCommandIdentifiers.AUTOMATIC_CONNECTION_CONFIG, enabled)
        _uiState.update {
            it.copy(
                automaticConnectionEnabled = enabled
            )
        }
    }

    fun sendPhoneMediaEQ(eq: FloatArray, phoneByte: Byte, mediaByte: Byte) {
        if (!canSendToEarbuds()) return
        service.aacpManager.sendPhoneMediaEQ(eq, phoneByte, mediaByte)
    }

    fun setLongPressAction(side: String, action: StemAction) {
        if (!::sharedPreferences.isInitialized) return
        val prefKey = if (side.lowercase() == "left") "left_long_press_action" else "right_long_press_action"
        sharedPreferences.edit { putString(prefKey, action.name) }
        _uiState.update {
            if (side.lowercase() == "left") it.copy(leftAction = action) else it.copy(rightAction = action)
        }
    }

    private fun countEnabledModes(byteValue: Int): Int {
        var count = 0
        if ((byteValue and 0x01) != 0) count++
        if ((byteValue and 0x02) != 0) count++
        if ((byteValue and 0x04) != 0) count++
        if ((byteValue and 0x08) != 0) count++
        return count
    }

    fun toggleListeningMode(modeBit: Int) {
        if (!canSendToEarbuds()) return
        // This changes one bit of a shared setting: a previous session's mask cannot be a base.
        if (ControlCommandIdentifiers.LISTENING_MODE_CONFIGS !in uiState.value.confirmedControlStates) return
        val currentByte = uiState.value.controlStates[ControlCommandIdentifiers.LISTENING_MODE_CONFIGS]
            ?.firstOrNull()?.toInt() ?: return
        val newValue = if ((currentByte and modeBit) != 0) {
            val temp = currentByte and modeBit.inv()
            if (countEnabledModes(temp) >= 2) temp else currentByte
        } else {
            currentByte or modeBit
        }
        setControlCommandByte(ControlCommandIdentifiers.LISTENING_MODE_CONFIGS, newValue.toByte())
        sharedPreferences.edit { putInt("long_press_byte", newValue) }
    }

    fun disconnect() {
        if (!canSendToEarbuds()) return
        connectionRequestJob?.cancel()
        service.disconnectAirPods()
        loadCurrentStatus()
    }
}
