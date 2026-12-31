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

@file:OptIn(ExperimentalEncodingApi::class)

package io.github.n0rthisle.applepods.services

//import io.github.n0rthisle.applepods.utils.CrossDevice
//import io.github.n0rthisle.applepods.utils.CrossDevicePackets
import android.Manifest
import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.Resources
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Binder
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.ParcelUuid
import android.os.PowerManager
import android.os.SystemClock
import android.telecom.TelecomManager
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import io.github.n0rthisle.applepods.PREFERENCE_HIDE_FROM_RECENTS
import io.github.n0rthisle.applepods.bluetooth.AACPManager
import io.github.n0rthisle.applepods.bluetooth.AacpConnectionSnapshot
import io.github.n0rthisle.applepods.bluetooth.AacpSessionTracker
import io.github.n0rthisle.applepods.bluetooth.AACPManager.Companion.StemPressType
import io.github.n0rthisle.applepods.bluetooth.AirPodsHeartRateSample
import io.github.n0rthisle.applepods.bluetooth.AIRPODS_ATT_PSM
import io.github.n0rthisle.applepods.bluetooth.asAttTransport
import io.github.n0rthisle.applepods.bluetooth.listenForAirPodsAtt
import io.github.n0rthisle.applepods.bluetooth.ATTManagerv2
import io.github.n0rthisle.applepods.bluetooth.BLE_CONNECTION_STATE_DISCONNECTED
import io.github.n0rthisle.applepods.bluetooth.BLEManager
import io.github.n0rthisle.applepods.bluetooth.BluetoothConnectionManager
import io.github.n0rthisle.applepods.bluetooth.HeartRateServiceResolution
import io.github.n0rthisle.applepods.bluetooth.createBluetoothSocket
import io.github.n0rthisle.applepods.data.AirPodsInstance
import io.github.n0rthisle.applepods.data.AirPodsModels
import io.github.n0rthisle.applepods.data.AirPodsNotifications
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.AirPodsMax
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.data.Capability
import io.github.n0rthisle.applepods.data.EarbudSettingsSnapshotStore
import io.github.n0rthisle.applepods.data.CustomEq
import io.github.n0rthisle.applepods.data.StemAction
import io.github.n0rthisle.applepods.data.XposedRemotePrefProvider
import io.github.n0rthisle.applepods.data.isHeadTrackingData
import io.github.n0rthisle.applepods.diagnostics.PacketLogRepository
import io.github.n0rthisle.applepods.keepbridge.KeepHeartRateBridge
import io.github.n0rthisle.applepods.keepbridge.KeepHeartRateLeaseController
import io.github.n0rthisle.applepods.milink.AndroidMiLinkBridgeTransport
import io.github.n0rthisle.applepods.milink.MiLinkAirPodsBridge
import io.github.n0rthisle.applepods.milink.MiLinkAirPodsControls
import io.github.n0rthisle.applepods.milink.MiLinkAirPodsState
import io.github.n0rthisle.applepods.milink.MiLinkAirPodsStateSource
import io.github.n0rthisle.applepods.milink.SpatialAudioChange
import io.github.n0rthisle.applepods.notifications.ConnectionCard
import io.github.n0rthisle.applepods.notifications.ConnectionIsland
import io.github.n0rthisle.applepods.notifications.ConnectionNotification
import io.github.n0rthisle.applepods.notifications.NotificationAnnouncementPlayback
import io.github.n0rthisle.applepods.notifications.NotificationAnnouncementRoutePolicy
import io.github.n0rthisle.applepods.utils.GestureDetector
import io.github.n0rthisle.applepods.utils.HeadTracking
import io.github.n0rthisle.applepods.utils.MediaController
import io.github.n0rthisle.applepods.utils.MediaController.DEFAULT_CONVERSATION_VOLUME_PERCENT
import io.github.n0rthisle.applepods.utils.RootHeadTrackerBridge
import io.github.n0rthisle.applepods.utils.RootAvrcpVolumeController
import io.github.n0rthisle.applepods.utils.RootSpatialAudioController
import io.github.n0rthisle.applepods.utils.SpatialAudioMode
import io.github.n0rthisle.applepods.utils.SpatialAudioPreferences
import io.github.n0rthisle.applepods.utils.SpatialAudioRootState
import io.github.n0rthisle.applepods.utils.AudioRequest
import io.github.n0rthisle.applepods.utils.RootBluetoothController
import io.github.n0rthisle.applepods.utils.batteryMetadata
import io.github.n0rthisle.applepods.utils.validLocalAddress
import io.github.n0rthisle.applepods.utils.runDiagnosticCommand
import java.util.concurrent.atomic.AtomicLong
import io.github.n0rthisle.applepods.utils.SystemApisUtils.DEVICE_TYPE_UNTETHERED_HEADSET
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_COMPANION_APP
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_DEVICE_TYPE
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_MAIN_ICON
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_MANUFACTURER_NAME
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_MODEL_NAME
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_UNTETHERED_CASE_ICON
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_UNTETHERED_CASE_LOW_BATTERY_THRESHOLD
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_UNTETHERED_LEFT_ICON
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_UNTETHERED_LEFT_LOW_BATTERY_THRESHOLD
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_UNTETHERED_RIGHT_ICON
import io.github.n0rthisle.applepods.utils.SystemApisUtils.METADATA_UNTETHERED_RIGHT_LOW_BATTERY_THRESHOLD
import io.github.n0rthisle.applepods.xiaomifix.NativePopupPreview
import io.github.n0rthisle.applepods.xiaomifix.XiaomiFixModule.PREFERENCE_NATIVE_CONNECTION_POPUPS
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

private const val TAG = "AirPodsService"
private const val NATIVE_CONNECTION_POPUP_TIMEOUT_MILLIS = 10_000L
private const val A2DP_DIRECT_VOLUME_RESYNC_DELAY_MS = 350L
private const val A2DP_VOLUME_RESYNC_DEBOUNCE_MS = 1_000L
private const val A2DP_VOLUME_PULSE_MS = 180L
private const val EARBUDS_UNAVAILABLE_REASON = "buds_unavailable"
private const val EXTRA_AACP_DISCONNECT_GENERATION = "aacp_disconnect_generation"
private const val AACP_CONNECT_TIMEOUT_MS = 5_000L
private const val SMART_ROUTING_TAKEOVER_TIMEOUT_MS = 12_000L
private const val SMART_ROUTING_PEER_TIMEOUT_MS = 2_500L
private val MEDIA_AUDIO_ATTRIBUTES = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build()

object ServiceManager {
    private var service: AirPodsService? = null

    @Synchronized
    fun getService(): AirPodsService? {
        return service
    }

    @Synchronized
    fun setService(service: AirPodsService?) {
        this.service = service
    }
}

// @Suppress("unused")
class AirPodsService : Service(), SharedPreferences.OnSharedPreferenceChangeListener {
    var macAddress = ""
    @Volatile var localMac = ""
    lateinit var aacpManager: AACPManager
    lateinit var attManager: ATTManagerv2
    var airpodsInstance: AirPodsInstance? = null
    var cameraActive = false
    private val earbudConnectionPolicy = EarbudConnectionPolicy()
    private val aacpSessions = AacpSessionTracker<BluetoothSocket>()
    val aacpConnectionState: StateFlow<AacpConnectionSnapshot> get() = aacpSessions.state
    private lateinit var settingsSnapshotStore: EarbudSettingsSnapshotStore

    internal fun savedAttSettings(connection: AacpConnectionSnapshot) =
        settingsSnapshotStore.loadAtt(connection.deviceAddress.orEmpty())

    internal fun sendEqualizer(generation: Long, eq: CustomEq): Boolean = aacpSessions.readSnapshot { session ->
        session.connected && session.generation == generation && aacpManager.sendCustomEqPacket(eq)
    }

    internal fun sendMicrophoneChoice(generation: Long, mode: Int): Boolean = aacpSessions.readSnapshot { session ->
        if (!session.connected || session.generation != generation || mode !in 0..2) return@readSnapshot false
        val address = session.deviceAddress ?: return@readSnapshot false
        if (!aacpManager.sendMicrophoneChoice(mode)) return@readSnapshot false
        settingsSnapshotStore.recordMicrophoneChoice(address, mode)
        true
    }

    fun getControlsForCurrentSession(): CurrentSessionControls = aacpSessions.readSnapshot { connection ->
        CurrentSessionControls(
            connection = connection,
            savedControls = settingsSnapshotStore.load(connection.deviceAddress.orEmpty())?.controls.orEmpty(),
            currentControls = if (connection.connected) {
                aacpManager.controlCommandStatusList.associate { it.identifier to it.value.copyOf() }
            } else emptyMap(),
            confirmedControls = if (connection.connected) {
                aacpManager.getConfirmedControlCommandStates()
            } else emptyMap(),
        )
    }
    @Volatile private var aacpBatterySampleGeneration: Long? = null
    private data class PendingNativePopup(
        val address: String,
        val connectedAt: Long,
        val surface: NativePopupPreview.Surface = NativePopupPreview.Surface.AUTOMATIC,
    )
    @Volatile private var pendingNativePopup: PendingNativePopup? = null
    private var nativePopupAudioAddress: String? = null
    private val nativePopupAudioProfiles = mutableSetOf<Int>()
    private var nativePopupRequested = false
    @Volatile private var disconnectedBecauseReversed = false
    // Access together with the AACP session so a delayed local report cannot outlive a handoff.
    private val smartRoutingPlayback = SmartRoutingPlayback()
    private var lastAudioSourceMac: String? = null
    private var lastAudioSourceType: AACPManager.Companion.AudioSourceType? = null
    private val remoteStreamingDevices = ConcurrentHashMap.newKeySet<String>()
    private var lastAacpControlRefreshAt = 0L
    private val aacpControlRefreshLock = Any()
    @Volatile private var lastA2dpVolumeResyncAt = 0L
    private val a2dpVolumeResyncGeneration = AtomicLong()
    @Volatile private var earlyA2dpVolumeResyncInFlight = false
    private val spatialHeadTrackerBridge by lazy { RootHeadTrackerBridge(applicationInfo.sourceDir) }
    private val rootBluetooth by lazy { RootBluetoothController(this) }
    private val audioRequestId = AtomicLong()
    private val audioRequestLock = Mutex()
    private val metadataLock = Mutex()
    private var lastMetadata: Pair<String, Map<Int, String>>? = null
    private var lastBattery: Triple<String, Long, Map<Int, String>>? = null
    private val batteryRevision = AtomicLong()
    @Volatile private var lastAudioRequest: Triple<String, Long, AudioRequest>? = null
    @Volatile private var pausedForWear = false
    @Volatile private var headsetAddress: String? = null
    private val rootAvrcpVolumeController by lazy { RootAvrcpVolumeController(this) }
    private val spatialAudioController by lazy { RootSpatialAudioController(this) }
    private val audioFeatureScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    @Volatile private var smartRoutingTakeoverJob: Job? = null
    private var smartRoutingTakeoverForCall = false
    private var appleDeviceEmulationObservationJob: Job? = null
    @Volatile private var vendorAttSettingsRequested = false
    private val heartRateProbeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val heartRateProbeLock = Any()
    private var heartRateProbeJob: Job? = null
    private var heartRateOwnershipTimeoutJob: Job? = null
    private var heartRateOwnershipSettleJob: Job? = null
    private var heartRateRemoteReleaseJob: Job? = null
    private val heartRateRemoteTakeoverGate = HeartRateRemoteTakeoverGate()
    private var pendingHeartRateStopAcknowledgement: CompletableDeferred<Unit>? = null
    private var heartRateProbeGeneration = 0L
    private var lastHeartRateOwnershipRequestAt = 0L
    private var lastKeepBridgeSyncReplyAt = 0L
    private val keepHeartRateBridgeToken = UUID.randomUUID().toString()
    private val keepHeartRateLeaseController = KeepHeartRateLeaseController()
    private var keepHeartRateLeaseTimeoutJob: Job? = null
    @Volatile
    private var heartRateProbeRequested = false
    private val _heartRateProbeEnabled = MutableStateFlow(false)
    val heartRateProbeEnabled: StateFlow<Boolean> get() = _heartRateProbeEnabled
    private val _heartRateProbeStreaming = MutableStateFlow(false)
    val heartRateProbeStreaming: StateFlow<Boolean> get() = _heartRateProbeStreaming
    @Volatile
    private var lastHeartRateSampleElapsedRealtime = 0L
    private var heartRateWarmupRemaining = 0
    private val _heartRateSample = MutableStateFlow<AirPodsHeartRateSample?>(null)
    val heartRateSample: StateFlow<AirPodsHeartRateSample?> get() = _heartRateSample
    @Volatile private var isAirPodsA2dpPlaying = false
    private val spatialAudioTransitions = SpatialAudioModeTransitions()
    private var spatialAudioTransitionJob: Job? = null
    private val spatialAudioTransitionMutex = Mutex()
    @Volatile private var spatialAudioPlatformTouched = false
    @Volatile private var spatialAudioPlatformOffConfirmed = false
    private val connectionNotification by lazy {
        ConnectionNotification(this, ::readConnectionCard, ::switchConnectionMode)
    }
    private var miLinkBridge: MiLinkAirPodsBridge? = null

    data class ServiceConfig(
        var deviceName: String = "AirPods",
        var earDetectionEnabled: Boolean = true,
        var conversationalAwarenessPauseMusic: Boolean = false,
        var relativeConversationalAwarenessVolume: Boolean = true,
        var headGestures: Boolean = true,
        var disconnectWhenNotWearing: Boolean = false,
        var conversationalAwarenessVolume: Int = DEFAULT_CONVERSATION_VOLUME_PERCENT,
        var bleOnlyMode: Boolean = false,

        // AirPods state-based takeover
        var takeoverWhenDisconnected: Boolean = false,
        var takeoverWhenIdle: Boolean = true,
        var takeoverWhenMusic: Boolean = false,
        var takeoverWhenCall: Boolean = true,

        // Phone state-based takeover
        var takeoverWhenRingingCall: Boolean = true,
        var takeoverWhenMediaStart: Boolean = true,

        var leftSinglePressAction: StemAction = StemAction.defaultActions[StemPressType.SINGLE_PRESS]!!,
        var rightSinglePressAction: StemAction = StemAction.defaultActions[StemPressType.SINGLE_PRESS]!!,

        var leftDoublePressAction: StemAction = StemAction.defaultActions[StemPressType.DOUBLE_PRESS]!!,
        var rightDoublePressAction: StemAction = StemAction.defaultActions[StemPressType.DOUBLE_PRESS]!!,

        var leftTriplePressAction: StemAction = StemAction.defaultActions[StemPressType.TRIPLE_PRESS]!!,
        var rightTriplePressAction: StemAction = StemAction.defaultActions[StemPressType.TRIPLE_PRESS]!!,

        var leftLongPressAction: StemAction = StemAction.defaultActions[StemPressType.LONG_PRESS]!!,
        var rightLongPressAction: StemAction = StemAction.defaultActions[StemPressType.LONG_PRESS]!!,

        var cameraAction: StemPressType? = null,

        // AirPods device information
        var airpodsName: String = "",
        var airpodsModelNumber: String = "",
        var airpodsManufacturer: String = "",
        var airpodsSerialNumber: String = "",
        var airpodsLeftSerialNumber: String = "",
        var airpodsRightSerialNumber: String = "",
        var airpodsVersion1: String = "",
        var airpodsVersion2: String = "",
        var airpodsVersion3: String = "",
        var airpodsHardwareRevision: String = "",
        var airpodsUpdaterIdentifier: String = "",

        // phone's mac, needed for tipi
        var selfMacAddress: String = ""
    )

    private lateinit var config: ServiceConfig

    inner class LocalBinder : Binder() {
        fun getService(): AirPodsService = this@AirPodsService
    }

    private lateinit var sharedPreferences: SharedPreferences
    private lateinit var packetLogRepository: PacketLogRepository

    private lateinit var telephonyManager: TelephonyManager
    private lateinit var phoneStateListener: TelephonyCallback

    @Volatile private var handleIncomingCallOnceConnected = false

    lateinit var bleManager: BLEManager

    companion object {
        const val ACTION_HEART_RATE_PROBE_START =
            "io.github.n0rthisle.applepods.action.HEART_RATE_PROBE_START"
        const val ACTION_HEART_RATE_PROBE_STOP =
            "io.github.n0rthisle.applepods.action.HEART_RATE_PROBE_STOP"
        const val ACTION_HEART_RATE_PROBE_STATUS =
            "io.github.n0rthisle.applepods.action.HEART_RATE_PROBE_STATUS"
        private const val LEGACY_HEART_RATE_PROBE_PREFERENCE = "heart_rate_probe_enabled"
        private const val HEART_RATE_FIRST_SAMPLE_TIMEOUT_MILLIS = 10_000L
        private const val HEART_RATE_STALL_TIMEOUT_MILLIS = 6_000L
        private const val HEART_RATE_OWNERSHIP_TIMEOUT_MILLIS = 10_000L
        private const val HEART_RATE_OWNERSHIP_REQUEST_DEBOUNCE_MILLIS = 1_000L
        private const val HEART_RATE_OWNERSHIP_SETTLE_MILLIS = 750L
        private const val HEART_RATE_STOP_ACK_TIMEOUT_MILLIS = 1_200L
        private const val HEART_RATE_WARMUP_SAMPLES = 3
        private val HEART_RATE_RETRY_BACKOFF_MILLIS = longArrayOf(500L, 1_000L, 2_000L)

        init {
            System.loadLibrary("bluetooth_socket")
        }
    }

    private val bleStatusListener = object : BLEManager.AirPodsStatusListener {
        @SuppressLint("NewApi")
        override fun onDeviceStatusChanged(
            device: BLEManager.AirPodsStatus, previousStatus: BLEManager.AirPodsStatus?
        ) {
            updateEarbudProximity(device)
            if (device.connectionState == BLE_CONNECTION_STATE_DISCONNECTED &&
                previousStatus?.connectionState != BLE_CONNECTION_STATE_DISCONNECTED &&
                config.takeoverWhenDisconnected && !disconnectedBecauseReversed &&
                BluetoothConnectionManager.aacpSocket?.isConnected != true
            ) {
                reconnectControl("Restoring AACP connection after BLE reported disconnection")
            }
            Log.d(TAG, "Device status changed")
            publishProximityBattery()
        }

        override fun onBroadcastFromNewAddress(device: BLEManager.AirPodsStatus) {
            updateEarbudProximity(device)
            if (device.maxVariant != null) publishProximityBattery()
            Log.d(TAG, "New address detected")
        }

        override fun onLidStateChanged(
            lidOpen: Boolean,
        ) {
            if (lidOpen) {
                Log.d(TAG, "Lid opened")
                publishProximityBattery()
            } else {
                Log.d(TAG, "Lid closed")
            }
        }

        override fun onEarStateChanged(
            device: BLEManager.AirPodsStatus, leftInEar: Boolean, rightInEar: Boolean
        ) {
            updateEarbudProximity(device)
            Log.d(TAG, "Ear state changed - Left: $leftInEar, Right: $rightInEar")

            // In BLE-only mode, ear detection is purely based on BLE data
            if (config.bleOnlyMode) {
                Log.d(TAG, "BLE-only mode: ear detection from BLE data")
            }
        }

        override fun onBatteryChanged(device: BLEManager.AirPodsStatus) {
            updateEarbudProximity(device)
            publishProximityBattery()
            Log.d(TAG, "Battery changed")
        }

        override fun onDeviceDisappeared() {
            Log.d(TAG, "All disappeared")
        }
    }

    private fun publishProximityBattery() {
        if (BluetoothConnectionManager.aacpSocket?.isConnected == true) return
        val status = bleManager.getMostRecentStatus() ?: return
        batteryNotification.setBatteryDirect(status.batteries())
        sendBatteryBroadcast()
    }

    private fun updateEarbudProximity(status: BLEManager.AirPodsStatus) {
        if (status.maxVariant != null) {
            earbudConnectionPolicy.onHeadphones()
            return
        }
        val action = earbudConnectionPolicy.onProximity(
            lidOpen = status.lidOpen,
            leftInEar = status.isLeftInEar,
            rightInEar = status.isRightInEar,
            leftCharging = status.isLeftCharging,
            rightCharging = status.isRightCharging,
            leftBattery = status.leftBattery,
            rightBattery = status.rightBattery
        )
        if (action.audioAction == EarbudConnectionPolicy.AudioAction.DISCONNECT) {
            disconnectAudio(currentOrSavedAirPodsDevice(), EARBUDS_UNAVAILABLE_REASON)
        }
        disconnectControlWhenInCase()
        if (action.reconnectControl) {
            reconnectControl("Restoring AACP connection after case opening or earbud removal")
        }
    }

    @SuppressLint("MissingPermission")
    private fun reconnectControl(reason: String) {
        if (config.bleOnlyMode ||
            checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED
        ) return
        val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return
        val target = currentOrSavedAirPodsDevice() ?: return
        if (!adapter.isEnabled) return
        audioFeatureScope.launch(Dispatchers.IO) {
            val requestJob = coroutineContext[Job] ?: return@launch
            if (!adapter.isEnabled || !earbudConnectionPolicy.canConnectControl) return@launch
            Log.i(TAG, reason)
            connectToSocket(adapter, target, requestActive = { requestJob.isActive })
        }
    }

    private fun disconnectControlWhenInCase() {
        if (earbudConnectionPolicy.canConnectControl) return
        val socket = BluetoothConnectionManager.aacpSocket ?: return
        if (finishAacpSession(socket, aacpConnectionState.value.generation,
                "buds in closed case", sendStop = true)) {
            Log.i(TAG, "Closed AACP connection: buds in closed case")
        }
    }

    internal fun requestVendorAttSettings(requested: Boolean) {
        aacpSessions.readSnapshot { connection ->
            if (vendorAttSettingsRequested == requested) return@readSnapshot
            vendorAttSettingsRequested = requested
            configureVendorAttSocket(connection)
        }
    }

    @SuppressLint("MissingPermission")
    private fun configureVendorAttSocket(connection: AacpConnectionSnapshot) {
        val remotePreferences = XposedRemotePrefProvider.create()
        if (!remotePreferences.getBoolean("vendor_id_hook", false)) {
            attManager.disconnected()
            return
        }
        val socket = aacpSessions.currentKey() ?: return
        val target = device ?: return
        if (!connection.connected || !socket.isConnected ||
            BluetoothConnectionManager.aacpSocket !== socket ||
            !target.address.equals(connection.deviceAddress, ignoreCase = true)
        ) return
        val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return
        attManager.listen(
            key = socket,
            factory = {
                createBluetoothSocket(
                    adapter, target,
                    ParcelUuid.fromString("00000000-0000-0000-0000-000000000000"),
                    AIRPODS_ATT_PSM
                ).asAttTransport()
            },
            openListener = { listenForAirPodsAtt(adapter, target) },
            settingsRequested = vendorAttSettingsRequested,
            onSettingsValue = { handle, value ->
                settingsSnapshotStore.recordAtt(connection.deviceAddress.orEmpty(), handle, value)
            },
            isValid = {
                // ATT already holds its own lock. Only read the published AACP snapshot here.
                val current = aacpConnectionState.value
                current.connected &&
                    current.generation == connection.generation &&
                    BluetoothConnectionManager.aacpSocket === socket && socket.isConnected &&
                    remotePreferences.getBoolean("vendor_id_hook", false)
            }
        )
    }

    private fun finishAacpSession(
        socket: BluetoothSocket,
        generation: Long,
        reason: String,
        sendStop: Boolean = false,
        announce: Boolean = true
    ): Boolean {
        if (!aacpSessions.isCurrent(socket, generation)) return false
        if (!aacpSessions.retire(socket, generation, mayRetire = {
                reason != "buds in closed case" || !earbudConnectionPolicy.canConnectControl
            }) {
                resetHeartRateMonitoringForSession(reason = reason, sendStop = sendStop)
                BluetoothConnectionManager.aacpSocket = null
                aacpManager.disconnected()
                smartRoutingPlayback.reset()
                pausedForWear = false
                lastAudioSourceMac = null
                lastAudioSourceType = null
                device = null
                isAirPodsA2dpPlaying = false
                remoteStreamingDevices.clear()
                publishKeepHeartRateState()
            }) return false
        connectionNotification.refresh()
        attManager.disconnected(socket)
        runCatching { socket.close() }.onFailure { Log.w(TAG, "Unable to close AACP connection", it) }
        val current = aacpConnectionState.value
        if (current.generation == generation && !current.connected) {
            cancelPendingAirPodsAbsoluteVolumeResync("AACP disconnected")
            rootAvrcpVolumeController.cancel()
            updateSpatialAudioTracking("AACP disconnected")
            miLinkBridge?.publishState("AirPods disconnected")
        }
        if (announce) sendBroadcast(Intent(AirPodsNotifications.AIRPODS_DISCONNECTED)
            .setPackage(packageName)
            .putExtra(EXTRA_AACP_DISCONNECT_GENERATION, generation))
        return true
    }

    @SuppressLint("MissingPermission")
    private fun currentOrSavedAirPodsDevice(): BluetoothDevice? {
        device?.let { return it }
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return null
        val address = macAddress.ifBlank { sharedPreferences.getString("mac_address", "").orEmpty() }
        return getSystemService(BluetoothManager::class.java).adapter.bondedDevices
            .firstOrNull { it.address.equals(address, ignoreCase = true) }
    }

    fun isBluetoothSocketExempted(): Boolean {
        return try {
            BluetoothSocket::class.java.declaredConstructors // will throw if still blocked
            true
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag", "HardwareIds")
    override fun onCreate() {
        super.onCreate()
        blockedAtCreation = io.github.n0rthisle.applepods.utils.BackgroundStartGuard.isBlocked(this)
        io.github.n0rthisle.applepods.utils.ProcessLifecycleTrace.record("airpods_service_create", "blocked=$blockedAtCreation")
        if (blockedAtCreation) {
            Log.i(TAG, "Ignoring background service creation after user stop")
            stopSelf()
            return
        }
        Log.i(TAG, "lib exempt worked: ${isBluetoothSocketExempted()}")

        // Remove legacy SharedPreferences packet log file from older builds to avoid stale raw dumps.
        runCatching { deleteSharedPreferences(PacketLogRepository.LEGACY_PREFERENCES_NAME) }
        packetLogRepository = PacketLogRepository()

        sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE)
        settingsSnapshotStore = EarbudSettingsSnapshotStore(
            getSharedPreferences(EarbudSettingsSnapshotStore.PREFERENCES_NAME, MODE_PRIVATE)
        )
        // Heart-rate monitoring belongs to the current AirPods ownership session. Restoring it
        // after a process restart or a later Bluetooth connection leaves the UI enabled without
        // a valid sensor session, so discard the value written by older builds.
        sharedPreferences.edit { remove(LEGACY_HEART_RATE_PROBE_PREFERENCE) }
        heartRateProbeRequested = false
        _heartRateProbeEnabled.value = false
        initializeConfig()

        aacpManager = AACPManager()
        initializeAACPManagerCallback()

        attManager = ATTManagerv2(log = { Log.d("ATTManager", it) })
        appleDeviceEmulationObservationJob = audioFeatureScope.launch {
            XposedRemotePrefProvider.create().observeBoolean("vendor_id_hook", false).collect {
                aacpSessions.readSnapshot(::configureVendorAttSocket)
            }
        }

        sharedPreferences.registerOnSharedPreferenceChangeListener(this)

        localMac = config.selfMacAddress.uppercase().takeIf(::validLocalAddress).orEmpty()
        if (localMac.isEmpty()) {
            audioFeatureScope.launch(Dispatchers.IO) {
                val secure = runDiagnosticCommand(
                    listOf("su", "-c", "settings get secure bluetooth_address")
                ).output.trim().uppercase()
                val address = secure.takeIf(::validLocalAddress) ?: rootBluetooth.localAddress()
                if (address.isNotEmpty()) withContext(Dispatchers.Main) {
                    localMac = address
                    config.selfMacAddress = address
                    sharedPreferences.edit { putString("self_mac_address", address) }
                }
            }
        }

        ServiceManager.setService(this)
        connectionNotification.start()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            initGestureDetector()
        } else {
            gestureDetector = null
            config.headGestures = false
            sharedPreferences.edit { putBoolean("head_gestures", false) }
            Log.d(TAG, "Head gestures disabled as device is running Android 9 or below")
        }

        bleManager = BLEManager(this)
        bleManager.setAirPodsStatusListener(bleStatusListener)

        sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE)

        with(sharedPreferences) {
            edit {
                if (!contains("conversational_awareness_pause_music")) putBoolean(
                    "conversational_awareness_pause_music", false
                )
                if (!contains("personalized_volume")) putBoolean("personalized_volume", false)
                if (!contains("automatic_ear_detection")) putBoolean(
                    "automatic_ear_detection", true
                )
                if (!contains("long_press_nc")) putBoolean("long_press_nc", true)
                if (!contains("single_anc")) putBoolean("single_anc", true)
                if (!contains("long_press_transparency")) putBoolean(
                    "long_press_transparency", true
                )
                if (!contains("conversational_awareness")) putBoolean(
                    "conversational_awareness", true
                )
                if (!contains("relative_conversational_awareness_volume")) putBoolean(
                    "relative_conversational_awareness_volume", true
                )
                if (!contains("long_press_adaptive")) putBoolean("long_press_adaptive", true)
                if (!contains("loud_sound_reduction")) putBoolean("loud_sound_reduction", true)
                if (!contains("long_press_off")) putBoolean("long_press_off", false)
                if (!contains("volume_control")) putBoolean("volume_control", true)
                if (!contains("head_gestures")) putBoolean("head_gestures", true)
                if (!contains("disconnect_when_not_wearing")) putBoolean(
                    "disconnect_when_not_wearing", false
                )

                // AirPods state-based takeover
                if (!contains("takeover_when_disconnected")) putBoolean(
                    "takeover_when_disconnected", false
                )
                if (!contains("takeover_when_idle")) putBoolean("takeover_when_idle", false)
                if (!contains("takeover_when_music")) putBoolean("takeover_when_music", false)
                if (!contains("takeover_when_call")) putBoolean("takeover_when_call", false)

                // Phone state-based takeover
                if (!contains("takeover_when_ringing_call")) putBoolean(
                    "takeover_when_ringing_call", false
                )
                if (!contains("takeover_when_media_start")) putBoolean(
                    "takeover_when_media_start", false
                )

                if (!contains("adaptive_strength")) putInt("adaptive_strength", 51)
                if (!contains("tone_volume")) putInt("tone_volume", 75)
                if (!contains("conversational_awareness_volume")) putInt(
                    "conversational_awareness_volume", DEFAULT_CONVERSATION_VOLUME_PERCENT
                )

                if (!contains("name")) putString("name", "AirPods")

                if (!contains("left_single_press_action")) putString(
                    "left_single_press_action",
                    StemAction.defaultActions[StemPressType.SINGLE_PRESS]!!.name
                )
                if (!contains("right_single_press_action")) putString(
                    "right_single_press_action",
                    StemAction.defaultActions[StemPressType.SINGLE_PRESS]!!.name
                )
                if (!contains("left_double_press_action")) putString(
                    "left_double_press_action",
                    StemAction.defaultActions[StemPressType.DOUBLE_PRESS]!!.name
                )
                if (!contains("right_double_press_action")) putString(
                    "right_double_press_action",
                    StemAction.defaultActions[StemPressType.DOUBLE_PRESS]!!.name
                )
                if (!contains("left_triple_press_action")) putString(
                    "left_triple_press_action",
                    StemAction.defaultActions[StemPressType.TRIPLE_PRESS]!!.name
                )
                if (!contains("right_triple_press_action")) putString(
                    "right_triple_press_action",
                    StemAction.defaultActions[StemPressType.TRIPLE_PRESS]!!.name
                )
                if (!contains("left_long_press_action")) putString(
                    "left_long_press_action",
                    StemAction.defaultActions[StemPressType.LONG_PRESS]!!.name
                )
                if (!contains("right_long_press_action")) putString(
                    "right_long_press_action",
                    StemAction.defaultActions[StemPressType.LONG_PRESS]!!.name
                )
                if (!contains("camera_action")) putString("camera_action", "SINGLE_PRESS")

            }
        }

        initializeConfig()

        externalBroadcastReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == "io.github.n0rthisle.applepods.SET_ANC_MODE") {
                    if (intent.hasExtra("mode")) {
                        val mode = intent.getIntExtra("mode", -1)
                        if (mode in 1..4) {
                            aacpManager.sendControlCommand(
                                AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value,
                                mode
                            )
                        }
                    } else {
                        val currentMode = ancNotification.status
                        val configByte = sharedPreferences.getInt("long_press_byte", 0b0111)
                        val allowOffModeValue =
                            aacpManager.controlCommandStatusList.find { it.identifier == AACPManager.Companion.ControlCommandIdentifiers.ALLOW_OFF_OPTION }
                        val allowOffMode =
                            allowOffModeValue?.value?.takeIf { it.isNotEmpty() }?.get(0) == 0x01.toByte() || sharedPreferences.getBoolean("off_listening_mode", true)
                        val nextMode = getNextMode(currentMode = currentMode, configByte = configByte, allowOffMode)

                        aacpManager.sendControlCommand(
                            AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value,
                            nextMode
                        )
                        Log.d(
                            TAG,
                            "Cycling ANC mode from $currentMode to $nextMode"
                        )
                    }
                } else if (intent?.action == "io.github.n0rthisle.applepods.CONVO_DETECT") {
                    if (intent.hasExtra("enabled")) {
                        val enabled = intent.getBooleanExtra("enabled", false)
                        aacpManager.sendControlCommand(
                            AACPManager.Companion.ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value,
                            enabled
                        )
                    }
                } else if (intent?.action == KeepHeartRateBridge.ACTION_STATE_REQUEST) {
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastKeepBridgeSyncReplyAt >= 250L) {
                        lastKeepBridgeSyncReplyAt = now
                        publishKeepHeartRateState()
                    }
                } else if (intent?.action == KeepHeartRateBridge.ACTION_HEART_RATE_LEASE) {
                    val senderPackage = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        sentFromPackage
                    } else {
                        null
                    }
                    if (senderPackage != null && senderPackage != KeepHeartRateBridge.KEEP_PACKAGE) {
                        Log.w("HeartRateProbe", "rejected Keep lease broadcast from $senderPackage")
                        return
                    }
                    val token = intent.getStringExtra(KeepHeartRateBridge.EXTRA_BRIDGE_TOKEN)
                    if (token != keepHeartRateBridgeToken) {
                        Log.w("HeartRateProbe", "rejected Keep lease with stale/missing token")
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastKeepBridgeSyncReplyAt >= 250L) {
                            lastKeepBridgeSyncReplyAt = now
                            publishKeepHeartRateState()
                        }
                        return
                    }
                    val leaseAction = intent.getStringExtra(KeepHeartRateBridge.EXTRA_LEASE_ACTION)
                    val leaseReason = intent.getStringExtra(KeepHeartRateBridge.EXTRA_LEASE_REASON) ?: "keep"
                    handleKeepHeartRateLease(leaseAction, leaseReason)
                }
            }
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(externalBroadcastReceiver, externalBroadcastFilter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(
                externalBroadcastReceiver, externalBroadcastFilter
            )
        }
        initializeMiLinkBridge()
        val audioManager = this@AirPodsService.getSystemService(AUDIO_SERVICE) as AudioManager
        MediaController.initialize(
            audioManager, this@AirPodsService.getSharedPreferences(
                "settings", MODE_PRIVATE
            ), getSystemService(PowerManager::class.java)
        )
//        Log.d(TAG, "Initializing CrossDevice")
//        CoroutineScope(Dispatchers.IO).launch {
//            CrossDevice.init(this@AirPodsService)
//            Log.d(TAG, "CrossDevice initialized")
//        }

        sharedPreferences = getSharedPreferences("settings", MODE_PRIVATE)
        macAddress = sharedPreferences.getString("mac_address", "") ?: ""
        // Bind the existing model cache before a new device can replace mac_address.
        if (!sharedPreferences.contains("airpods_model_address") && macAddress.isNotBlank()) {
            sharedPreferences.edit { putString("airpods_model_address", macAddress) }
        }

        telephonyManager = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
        phoneStateListener = object: TelephonyCallback(), TelephonyCallback.CallStateListener {
            override fun onCallStateChanged(state: Int) {
                traceConnectionEvent("call_state_changed", "state=$state previousInCall=$isInCall")
                when (state) {
                    TelephonyManager.CALL_STATE_RINGING -> {
                        val leAvailableForAudio =
                            bleManager.getMostRecentStatus()?.isLeftInEar == true || bleManager.getMostRecentStatus()?.isRightInEar == true
//                        if ((CrossDevice.isAvailable && !isConnectedLocally && earDetectionNotification.status.contains(0x00)) || leAvailableForAudio) CoroutineScope(Dispatchers.IO).launch {
                        if (leAvailableForAudio) takeOver("call")
                        if (config.headGestures) {
                            handleIncomingCall()
                        }
                    }

                    TelephonyManager.CALL_STATE_OFFHOOK -> {
                        val leAvailableForAudio =
                            bleManager.getMostRecentStatus()?.isLeftInEar == true || bleManager.getMostRecentStatus()?.isRightInEar == true
//                        if ((CrossDevice.isAvailable && !isConnectedLocally && earDetectionNotification.status.contains(0x00)) || leAvailableForAudio) CoroutineScope(
                        if (leAvailableForAudio) takeOver("call")
                        isInCall = true
                    }

                    TelephonyManager.CALL_STATE_IDLE -> {
                        isInCall = false
                        if (smartRoutingTakeoverForCall) smartRoutingTakeoverJob?.cancel()
                        handleIncomingCallOnceConnected = false
                        gestureDetector?.stopDetection()
                    }
                }
            }
        }
        if (checkSelfPermission("android.permission.READ_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
            telephonyManager.registerTelephonyCallback(mainExecutor, phoneStateListener)
        }

        val serviceIntentFilter = IntentFilter().apply {
            addAction(BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED)
            addAction("android.bluetooth.device.action.ACL_CONNECTED")
            addAction("android.bluetooth.device.action.ACL_DISCONNECTED")
            addAction("android.bluetooth.device.action.BOND_STATE_CHANGED")
            addAction("android.bluetooth.device.action.NAME_CHANGED")
            addAction("android.bluetooth.adapter.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.adapter.action.STATE_CHANGED")
            addAction("android.bluetooth.headset.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.headset.action.VENDOR_SPECIFIC_HEADSET_EVENT")
            addAction("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
            addAction("android.bluetooth.a2dp.profile.action.PLAYING_STATE_CHANGED")
            addAction("android.bluetooth.device.action.UUID")
        }

        connectionReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == AirPodsNotifications.AIRPODS_CONNECTION_DETECTED) {
                    device = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        intent.getParcelableExtra("device", BluetoothDevice::class.java)!!
                    } else {
                        intent.getParcelableExtra("device") as BluetoothDevice?
                    }

                    if (config.deviceName == "AirPods" && device?.name != null) {
                        config.deviceName = device?.name ?: "AirPods"
                        sharedPreferences.edit { putString("name", config.deviceName) }
                    }

//                    Log.d("AirPodsCrossDevice", CrossDevice.isAvailable.toString())
//                    if (!CrossDevice.isAvailable) {
                    Log.d(TAG, "${config.deviceName} connected")
                    CoroutineScope(Dispatchers.IO).launch {
                        val bluetoothManager = getSystemService(BluetoothManager::class.java)
                        connectToSocket(bluetoothManager.adapter, device!!)
                    }
                    Log.d(TAG, "Setting metadata")
                    setMetadatas(device!!)
//                    isConnectedLocally = true
                    macAddress = device!!.address
                    sharedPreferences.edit {
                        putString("mac_address", macAddress)
                    }
                    miLinkBridge?.publishState("AirPods detected")
//                    }

                } else if (intent?.action == AirPodsNotifications.AIRPODS_DISCONNECTED) {
                    // Tagged notifications describe an already retired session.
                    if (intent.hasExtra(EXTRA_AACP_DISCONNECT_GENERATION)) return
                    BluetoothConnectionManager.aacpSocket?.let { socket ->
                        finishAacpSession(socket, aacpConnectionState.value.generation,
                            "AACP disconnected", announce = false)
                    }
                }
            }
        }
        val deviceIntentFilter = IntentFilter().apply {
            addAction(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED)
            addAction(AirPodsNotifications.AIRPODS_DISCONNECTED)
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(connectionReceiver, deviceIntentFilter, RECEIVER_NOT_EXPORTED)
            registerReceiver(bluetoothReceiver, serviceIntentFilter, RECEIVER_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag") registerReceiver(
                connectionReceiver, deviceIntentFilter
            )
            registerReceiver(bluetoothReceiver, serviceIntentFilter)
        }

        refreshCurrentA2dpPlaybackState("service startup")

        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter

        bluetoothAdapter.bondedDevices.forEach { device ->
            device.fetchUuidsWithSdp()
            if (device.uuids != null) {
                if (device.uuids.contains(ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a"))) {
                    bluetoothAdapter.getProfileProxy(
                        this, object : BluetoothProfile.ServiceListener {
                            @SuppressLint("NewApi")
                            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                                if (profile == BluetoothProfile.A2DP) {
                                    val connectedDevices = proxy.connectedDevices
                                    if (device in connectedDevices) {
//                                        if (!CrossDevice.isAvailable) {
                                        CoroutineScope(Dispatchers.IO).launch {
                                            connectToSocket(bluetoothAdapter, device)
                                        }
                                        setMetadatas(device)
                                        macAddress = device.address
                                        sharedPreferences.edit {
                                            putString("mac_address", macAddress)
                                        }
//                                        }
                                        sendBroadcast(
                                            Intent(AirPodsNotifications.AIRPODS_CONNECTED).apply {
                                                setPackage(packageName)
                                            })
                                    }
                                }
                                bluetoothAdapter.closeProfileProxy(profile, proxy)
                            }

                            override fun onServiceDisconnected(profile: Int) {}
                        }, BluetoothProfile.A2DP
                    )
                }
            }
        }

        CoroutineScope(Dispatchers.IO).launch {
            bleManager.startScanning()
        }
    }

    @Suppress("unused")
    fun cameraOpened() {
        Log.d(TAG, "Camera opened, gonna handle stem presses and take action if visible")
        cameraActive = true
        setupStemActions()
    }

    @Suppress("unused")
    fun cameraClosed() {
        cameraActive = false
        setupStemActions()
    }

    fun isCustomAction(
        action: StemAction?, default: StemAction?
    ): Boolean {
        return action != default
    }

    private fun handlesSinglePressInApp(): Boolean {
        val default = StemAction.defaultActions[StemPressType.SINGLE_PRESS]
        return isCustomAction(config.leftSinglePressAction, default) ||
            isCustomAction(config.rightSinglePressAction, default) ||
            (cameraActive && config.cameraAction == StemPressType.SINGLE_PRESS)
    }

    fun setupStemActions() {
        val doublePressDefault = StemAction.defaultActions[StemPressType.DOUBLE_PRESS]
        val triplePressDefault = StemAction.defaultActions[StemPressType.TRIPLE_PRESS]
        val longPressDefault = StemAction.defaultActions[StemPressType.LONG_PRESS]

        val singlePressCustomized = handlesSinglePressInApp()
        val doublePressCustomized =
            isCustomAction(config.leftDoublePressAction, doublePressDefault) || isCustomAction(
                config.rightDoublePressAction, doublePressDefault
            )
        val triplePressCustomized =
            isCustomAction(config.leftTriplePressAction, triplePressDefault) || isCustomAction(
                config.rightTriplePressAction, triplePressDefault
            )
        val longPressCustomized = isCustomAction(
            config.leftLongPressAction, longPressDefault
        ) || isCustomAction(
            config.rightLongPressAction, longPressDefault
        ) || (cameraActive && config.cameraAction == StemPressType.LONG_PRESS)
        Log.d(
            TAG,
            "Setting up stem actions: Single Press Customized: $singlePressCustomized, Double Press Customized: $doublePressCustomized, Triple Press Customized: $triplePressCustomized, Long Press Customized: $longPressCustomized"
        )
        aacpManager.sendStemConfigPacket(
            singlePressCustomized,
            doublePressCustomized,
            triplePressCustomized,
            longPressCustomized,
        )
    }

    @ExperimentalEncodingApi
    private fun initializeAACPManagerCallback() {
        aacpManager.setPacketCallback(object : AACPManager.PacketCallback {
            @SuppressLint("MissingPermission")
            override fun onBatteryInfoReceived(batteryInfo: ByteArray) {
                if (!batteryNotification.setBattery(batteryInfo)) return
                val batteries = batteryNotification.getBattery()
                if (batteries.singleOrNull()?.component == BatteryComponent.HEADPHONES) {
                    earbudConnectionPolicy.onHeadphones()
                }
                val batterySession = aacpConnectionState.value
                aacpBatterySampleGeneration = batterySession.generation.takeIf { batterySession.connected }
                if (pendingNativePopup != null) {
                    val sampledAt = SystemClock.elapsedRealtime()
                    audioFeatureScope.launch { showPendingNativeConnectionPopup(batterySession, sampledAt) }
                }
                sendBroadcast(Intent(AirPodsNotifications.BATTERY_DATA).apply {
                    putParcelableArrayListExtra("data", ArrayList(batteryNotification.getBattery()))
                    putExtra(AirPodsNotifications.EXTRA_BATTERY_FRESH_SAMPLE, true)
                    putExtra(AirPodsNotifications.EXTRA_CONNECTION_GENERATION, batterySession.generation)
                    setPackage(packageName)
                })
                sendBatteryBroadcast()
//                CrossDevice.sendRemotePacket(batteryInfo)
//                CrossDevice.batteryBytes = batteryInfo

                for (battery in batteryNotification.getBattery()) {
                    Log.d(
                        "AirPodsParser",
                        "${battery.getComponentName()}: ${battery.getStatusName()} at ${battery.level}% "
                    )
                }

                if (batteries.size == 3 && airpodsInstance?.model !is AirPodsMax) {
                    when (earbudConnectionPolicy.onBattery(
                        batteries.firstOrNull { it.component == BatteryComponent.LEFT }?.status,
                        batteries.firstOrNull { it.component == BatteryComponent.RIGHT }?.status
                    )) {
                        EarbudConnectionPolicy.AudioAction.CONNECT ->
                            if (smartRoutingPlayback.canClaimFromA2dp &&
                                lastAudioRequest != Triple(device?.address, batterySession.generation, AudioRequest.CONNECT)
                            ) connectAudio(device)
                        EarbudConnectionPolicy.AudioAction.DISCONNECT ->
                            disconnectAudio(currentOrSavedAirPodsDevice(), EARBUDS_UNAVAILABLE_REASON)
                        EarbudConnectionPolicy.AudioAction.NONE -> Unit
                    }
                    disconnectControlWhenInCase()
                }
            }

            override fun onEarDetectionReceived(earDetection: ByteArray) {
                val overEar = airpodsInstance?.model is AirPodsMax ||
                    getBatteryForCurrentSession().singleOrNull()?.component == BatteryComponent.HEADPHONES
                if (earDetection.size != 8 && !(overEar && earDetection.size == 7)) return
                val previous = earDetectionNotification.status
                earDetectionNotification.setStatus(earDetection, overEar)
                val current = earDetectionNotification.status
                sendBroadcast(Intent(AirPodsNotifications.EAR_DETECTION_DATA).apply {
                    putExtra("data", current.toByteArray())
                    setPackage(packageName)
                })
                processEarDetectionChange(previous, current)
            }

            override fun onConversationAwarenessReceived(conversationAwareness: ByteArray) {
                if (!conversationAwarenessNotification.setData(conversationAwareness)) {
                    Log.w(
                        "AirPodsParser",
                        "Ignoring incomplete conversation-awareness packet: " +
                            conversationAwareness.joinToString(" ") { "%02X".format(it) }
                    )
                    return
                }
                sendBroadcast(Intent(AirPodsNotifications.CA_DATA).apply {
                    putExtra("data", conversationAwarenessNotification.status)
                }.apply {
                    setPackage(packageName)
                })

                if (conversationAwarenessNotification.status == 1.toByte() || conversationAwarenessNotification.status == 2.toByte()) {
                    MediaController.startSpeaking()
                } else if (conversationAwarenessNotification.status == 6.toByte() ||conversationAwarenessNotification.status == 8.toByte() || conversationAwarenessNotification.status == 9.toByte()) {
                    MediaController.stopSpeaking()
                }

                Log.d(
                    "AirPodsParser",
                    "Conversation Awareness: ${conversationAwarenessNotification.status}"
                )
            }

            override fun onControlCommandReceived(controlCommand: ByteArray) {
                val command = AACPManager.ControlCommand.fromByteArray(controlCommand)
                // Packet callbacks run inside withCurrent(socket, generation). Persist replies only,
                // including when no Activity is bound; outgoing optimistic changes never reach here.
                val connection = aacpConnectionState.value
                val identifier = AACPManager.Companion.ControlCommandIdentifiers.fromByte(command.identifier)
                if (connection.connected && identifier != null) {
                    val address = connection.deviceAddress.orEmpty()
                    if (identifier in EarbudSettingsSnapshotStore.HEARING_PAIR) {
                        settingsSnapshotStore.recordHearingPair(address, aacpManager.getConfirmedControlCommandStates())
                    } else {
                        settingsSnapshotStore.recordConfirmed(address, identifier, command.value)
                    }
                }
                if (command.identifier == AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value) {
                    ancNotification.setStatus(byteArrayOf(command.value.takeIf { it.isNotEmpty() }
                        ?.get(0) ?: 0x00.toByte()))
                    sendANCBroadcast()
                }
            }

            override fun onOwnershipChangeReceived(owns: Boolean) {
                if (owns) {
                    heartRateOwnershipTimeoutJob?.cancel()
                    heartRateOwnershipTimeoutJob = null
                    stopOrphanedHeartRateSampling("AACP ownership acquired while disabled")
                    scheduleHeartRateProbeAfterOwnershipSettled(
                        "AirPods confirmed local ownership"
                    )
                    scheduleAirPodsAbsoluteVolumeResync(
                        "AACP ownership confirmed for this phone",
                        delayMs = 0L
                    )
                } else {
                    beginRemoteAudioHandoff()
                    heartRateOwnershipSettleJob?.cancel()
                    heartRateOwnershipSettleJob = null
                    if (heartRateRemoteReleaseJob?.isActive != true) {
                        resetHeartRateMonitoringForSession(
                            reason = "AACP ownership lost",
                            sendStop = true
                        )
                    }
                    prewarmAirPodsAbsoluteVolumeResync("AACP ownership lost")
                    cancelPendingAirPodsAbsoluteVolumeResync("AACP ownership lost")
                    Log.d(TAG, "ownership lost")
                }
            }

            override fun onOwnershipToFalseRequest(sender: String, reasonReverseTapped: Boolean) {
                val senderName =
                    aacpManager.connectedDevices.find { it.mac == sender }?.type ?: "Other device"
                Log.d(
                    TAG,
                    "other device has hijacked the connection, reasonReverseTapped: $reasonReverseTapped"
                )
                if (reasonReverseTapped) disconnectedBecauseReversed = true
                releaseAudioToPeer(
                    reason = "ownership requested by $senderName",
                    explicitRequest = true,
                )
            }

            override fun onRemoteStreamingStateChanged(sender: String, isStreaming: Boolean) {
                handleRemoteStreamingStateChanged(
                    sender = sender,
                    isStreaming = isStreaming,
                    reason = "remote Smart Routing host started streaming"
                )
            }

            override fun onDeviceInformationReceived(deviceInformation: AACPManager.Companion.AirPodsInformation) {
                Log.d(
                    "AirPodsParser",
                    "Device Information: name: ${deviceInformation.name}, modelNumber: ${deviceInformation.modelNumber}, manufacturer: ${deviceInformation.manufacturer}, serialNumber: ${deviceInformation.serialNumber}, version1: ${deviceInformation.version1}, version2: ${deviceInformation.version2}, hardwareRevision: ${deviceInformation.hardwareRevision}, updaterIdentifier: ${deviceInformation.updaterIdentifier}, leftSerialNumber: ${deviceInformation.leftSerialNumber}, rightSerialNumber: ${deviceInformation.rightSerialNumber}, version3: ${deviceInformation.version3}"
                )
                // Store in SharedPreferences
                sharedPreferences.edit {
                    putString("name", deviceInformation.name)
                    putString("airpods_model_number", deviceInformation.modelNumber)
                    putString("airpods_model_address", device?.address ?: macAddress)
                    putString("airpods_manufacturer", deviceInformation.manufacturer)
                    putString("airpods_serial_number", deviceInformation.serialNumber)
                    putString("airpods_left_serial_number", deviceInformation.leftSerialNumber)
                    putString("airpods_right_serial_number", deviceInformation.rightSerialNumber)
                    putString("airpods_version1", deviceInformation.version1)
                    putString("airpods_version2", deviceInformation.version2)
                    putString("airpods_version3", deviceInformation.version3)
                    putString("airpods_hardware_revision", deviceInformation.hardwareRevision)
                    putString("airpods_updater_identifier", deviceInformation.updaterIdentifier)
                }
                // Update config
                config.airpodsName = deviceInformation.name
                config.airpodsModelNumber = deviceInformation.modelNumber
                config.airpodsManufacturer = deviceInformation.manufacturer
                config.airpodsSerialNumber = deviceInformation.serialNumber
                config.airpodsLeftSerialNumber = deviceInformation.leftSerialNumber
                config.airpodsRightSerialNumber = deviceInformation.rightSerialNumber
                config.airpodsVersion1 = deviceInformation.version1
                config.airpodsVersion2 = deviceInformation.version2
                config.airpodsVersion3 = deviceInformation.version3
                config.airpodsHardwareRevision = deviceInformation.hardwareRevision
                config.airpodsUpdaterIdentifier = deviceInformation.updaterIdentifier

                val model = AirPodsModels.getModelByModelNumber(config.airpodsModelNumber)
                if (model is AirPodsMax) earbudConnectionPolicy.onHeadphones()
                if (model == null) airpodsInstance = null
                if (model != null) {
                    airpodsInstance = AirPodsInstance(
                        name = config.airpodsName,
                        model = model,
                        actualModelNumber = config.airpodsModelNumber,
                        serialNumber = config.airpodsSerialNumber,
                        leftSerialNumber = config.airpodsLeftSerialNumber,
                        rightSerialNumber = config.airpodsRightSerialNumber,
                        version1 = config.airpodsVersion1,
                        version2 = config.airpodsVersion2,
                        version3 = config.airpodsVersion3,
                    )
                    if (device != null) setMetadatas(device!!)
                }
                connectionNotification.refresh()
                miLinkBridge?.publishState("device information updated")
                sendBroadcast(
                    Intent(AirPodsNotifications.AIRPODS_INFORMATION_UPDATED).setPackage(
                        packageName
                    )
                )
                publishKeepHeartRateState()
            }

            @SuppressLint("NewApi")
            override fun onHeadTrackingReceived(headTracking: ByteArray) {
                if (isHeadTrackingActive) {
                    HeadTracking.processPacket(headTracking)?.let(spatialHeadTrackerBridge::submit)
                    processHeadTrackingData(headTracking)
                }
            }

            override fun onHeartRateReceived(sample: AirPodsHeartRateSample) {
                val (warmup, streamingStarted) = synchronized(heartRateProbeLock) {
                    if (!heartRateProbeRequested || !hasHeartRateControl()) return
                    lastHeartRateSampleElapsedRealtime = SystemClock.elapsedRealtime()
                    val wasStreaming = _heartRateProbeStreaming.value
                    val isWarmup = if (heartRateWarmupRemaining > 0) {
                        heartRateWarmupRemaining--
                        true
                    } else {
                        false
                    }
                    _heartRateProbeStreaming.value = !isWarmup
                    if (!isWarmup) _heartRateSample.value = sample
                    isWarmup to (!isWarmup && !wasStreaming)
                }
                if (streamingStarted) {
                    heartRateRemoteTakeoverGate.onHeartRateStreamingStarted()
                    Log.d(TAG, "Heart-rate stream active; armed for new remote playback")
                }
                publishKeepHeartRateState()
                Log.i(
                    "HeartRateProbe",
                    "sample bpm=${sample.bpm} sequence=${sample.sequence} service=${sample.service} " +
                        "status=0x${sample.statusTail.toString(16).padStart(6, '0')} warmup=$warmup"
                )
            }

            override fun onHeartRateServiceSettingAcknowledged() {
                val acknowledgement = synchronized(heartRateProbeLock) {
                    pendingHeartRateStopAcknowledgement
                }
                if (acknowledgement?.complete(Unit) == true) {
                    Log.i("HeartRateProbe", "sampling stop acknowledged before ownership release")
                }
            }

            override fun onProximityKeysReceived(proximityKeys: ByteArray) {
                val keys = aacpManager.parseProximityKeysResponse(proximityKeys)
                Log.d(
                    "AirPodsParser",
                    "Proximity keys received: count=${keys.size} types=${keys.keys.joinToString(",") { it.name }}"
                )
                sharedPreferences.edit {
                    for (key in keys) {
                        putString(key.key.name, Base64.encode(key.value))
                    }
                }
            }

            override fun onStemPressReceived(stemPress: ByteArray) {

                val (stemPressType, bud) = aacpManager.parseStemPressResponse(stemPress)

                Log.d(
                    "AirPodsParser",
                    "Stem press received: $stemPressType on $bud, cameraActive: $cameraActive, cameraAction: ${config.cameraAction}"
                )
                if (cameraActive && config.cameraAction != null && stemPressType == config.cameraAction) {
                        Runtime.getRuntime().exec(arrayOf("su", "-c", "input keyevent 27"))
                } else {
                    if (stemPressType == StemPressType.SINGLE_PRESS && !handlesSinglePressInApp()) return
                    val action = getActionFor(bud, stemPressType)
                    Log.d("AirPodsParser", "$bud $stemPressType action: $action")
                    action?.let { executeStemAction(it) }
                }
            }

            override fun onAudioSourceReceived(audioSource: ByteArray) {
                val previousMac = lastAudioSourceMac
                val previousType = lastAudioSourceType
                val currentSource = aacpManager.audioSource
                lastAudioSourceMac = currentSource?.mac
                lastAudioSourceType = currentSource?.type
                val playbackSource = when {
                    currentSource == null -> null
                    currentSource.type == AACPManager.Companion.AudioSourceType.NONE ->
                        SmartRoutingPlayback.Source.IDLE
                    localMac.isBlank() -> null
                    !currentSource.mac.equals(localMac, ignoreCase = true) ->
                        SmartRoutingPlayback.Source.PEER
                    currentSource.type == AACPManager.Companion.AudioSourceType.MEDIA ->
                        SmartRoutingPlayback.Source.LOCAL_MEDIA
                    else -> SmartRoutingPlayback.Source.LOCAL_OTHER
                }
                val playbackSourceChanged = playbackSource?.let(smartRoutingPlayback::updateSource) == true
                if (
                    currentSource != null &&
                    currentSource.type != AACPManager.Companion.AudioSourceType.NONE &&
                    currentSource.mac.equals(localMac, ignoreCase = true)
                ) {
                    remoteStreamingDevices.clear()
                    if (heartRateProbeRequested && hasHeartRateControl()) {
                        heartRateOwnershipTimeoutJob?.cancel()
                        heartRateOwnershipTimeoutJob = null
                        scheduleHeartRateProbeAfterOwnershipSettled("AirPods reported local audio source")
                    }
                }
                Log.d(
                    "AirPodsParser",
                    "Audio source changed mac: ${currentSource?.mac}, type: ${currentSource?.type?.name}"
                )
                if (
                    localMac != "" &&
                    currentSource != null &&
                    currentSource.type != AACPManager.Companion.AudioSourceType.NONE &&
                    !currentSource.mac.equals(localMac, ignoreCase = true)
                ) {
                    remoteStreamingDevices.add(currentSource.mac.uppercase())
                    Log.d(
                        "AirPodsParser",
                        "Audio source is another device; evaluating remote takeover"
                    )
                    handleRemoteStreamingStateChanged(
                        sender = currentSource.mac,
                        isStreaming = true,
                        reason = "AirPods audio source moved to remote ${currentSource.type.name} device"
                    )
                } else if (
                    previousMac != null &&
                    currentSource != null &&
                    currentSource.mac.equals(localMac, ignoreCase = true) &&
                    currentSource.type != AACPManager.Companion.AudioSourceType.NONE &&
                    (!previousMac.equals(localMac, ignoreCase = true) ||
                        previousType == AACPManager.Companion.AudioSourceType.NONE)
                ) {
                    remoteStreamingDevices.clear()
                    refreshAacpControlSession("audio source returned to this phone")
                    scheduleAirPodsAbsoluteVolumeResync(
                        "audio source returned to this phone",
                        delayMs = 0L
                    )
                }
                if (playbackSourceChanged) {
                    if (playbackSource == SmartRoutingPlayback.Source.LOCAL_MEDIA && isAirPodsA2dpPlaying) {
                        claimReportedA2dpPlayback()
                    }
                    reportSmartRoutingPlayback()
                }
            }

            override fun onConnectedDevicesReceived(connectedDevices: List<AACPManager.Companion.ConnectedDevice>) {
                for (device in connectedDevices) {
                    Log.d(
                        "AirPodsParser",
                        "Connected device: ${device.mac}, info1: ${device.info1}, info2: ${device.info2})"
                    )
                }
                val newDevices = connectedDevices.filter { newDevice ->
                    val notInOld = aacpManager.oldConnectedDevices.none { oldDevice ->
                        oldDevice.mac.equals(newDevice.mac, ignoreCase = true)
                    }
                    val notLocal = !newDevice.mac.equals(localMac, ignoreCase = true)
                    notInOld && notLocal
                }

                for (device in newDevices) {
                    Log.d(
                        "AirPodsParser",
                        "New connected device: ${device.mac}, info1: ${device.info1}, info2: ${device.info2})"
                    )
                    Log.d(
                        TAG,
                        "Sending new Tipi packet for device ${device.mac}, and sending media info to the device"
                    )
                    aacpManager.sendMediaInformationToDevice(
                        selfMacAddress = localMac,
                        targetMacAddress = device.mac,
                        streamingState = isLocalAirPodsStreaming(),
                    )
                    aacpManager.sendAddTiPiDevice(
                        selfMacAddress = localMac, targetMacAddress = device.mac
                    )
                }
            }

            override fun onHeadphoneAccommodationReceived(eqData: FloatArray) {
                sendBroadcast(
                    Intent(AirPodsNotifications.EQ_DATA).putExtra("eqData", eqData).apply {
                        setPackage(packageName)
                    })
            }

            override fun onCustomEqReceived(customEq: CustomEq) {
                // TODO
            }

            override fun onCapabilitiesReceived(capabilities: List<Capability>) {
                // TODO
            }

            override fun onUnknownPacketReceived(packet: ByteArray) {
                Log.d(
                    "AACPManager",
                    "Unknown packet received: ${packet.joinToString(" ") { "%02X".format(it) }}"
                )
            }
        })
    }

    private fun getActionFor(
        bud: AACPManager.Companion.StemPressBudType, type: StemPressType
    ): StemAction? {
        return when (type) {
            StemPressType.SINGLE_PRESS -> if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftSinglePressAction else config.rightSinglePressAction
            StemPressType.DOUBLE_PRESS -> if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftDoublePressAction else config.rightDoublePressAction
            StemPressType.TRIPLE_PRESS -> if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftTriplePressAction else config.rightTriplePressAction
            StemPressType.LONG_PRESS -> if (bud == AACPManager.Companion.StemPressBudType.LEFT) config.leftLongPressAction else config.rightLongPressAction
        }
    }

    private fun executeStemAction(action: StemAction) {
        when (action) {
            StemAction.PLAY_PAUSE -> MediaController.sendPlayPause()
            StemAction.PREVIOUS_TRACK -> MediaController.sendPreviousTrack()
            StemAction.NEXT_TRACK -> MediaController.sendNextTrack()
            StemAction.DIGITAL_ASSISTANT -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val intent = Intent(Intent.ACTION_VOICE_COMMAND).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    startActivity(intent)
                } else {
                    Log.w(
                        "AirPodsParser",
                        "Digital Assistant action is not supported on this Android version."
                    )
                }
            }

            StemAction.CYCLE_NOISE_CONTROL_MODES -> {
                Log.d("AirPodsParser", "Cycling noise control modes")
                sendBroadcast(Intent("io.github.n0rthisle.applepods.SET_ANC_MODE").apply {
                    setPackage(packageName)
                })
            }
        }
    }

    private fun processEarDetectionChange(previous: List<Byte>, current: List<Byte>) {
        val inEarData = previous.map { it == 0x00.toByte() }
        var justEnabledA2dp = false
        if (config.earDetectionEnabled) {
            val newInEarData = current.map { it == 0x00.toByte() }
            val inEar = newInEarData.all { it }

            pausedForWear = config.disconnectWhenNotWearing && !newInEarData.contains(true)
            if (newInEarData.contains(true) && inEarData == listOf(false, false)) {
                connectAudio(device)
                justEnabledA2dp = true
                registerA2dpConnectionReceiver()
                if (MediaController.getMusicActive()) {
                    MediaController.userPlayedTheMedia = true
                }
            } else if (newInEarData == listOf(false, false)) {
                MediaController.sendPause(force = true)
                if (config.disconnectWhenNotWearing) {
                    disconnectAudio(device, "not_wearing_preference")
                }
            }
            val wasNone = inEarData == listOf(false, false)
            val nowSingle = newInEarData.count { it } == 1

            if (wasNone && nowSingle) {
                MediaController.sendPlay()
                MediaController.iPausedTheMedia = false
                return
            }

            if (inEarData.contains(false) && newInEarData == listOf(true, true)) {
                Log.d("AirPodsParser", "User put in both AirPods from just one.")
                MediaController.userPlayedTheMedia = false
            }

            if (newInEarData.contains(false) && inEarData == listOf(true, true)) {
                Log.d("AirPodsParser", "User took one of two out.")
                MediaController.userPlayedTheMedia = false
            }

            Log.d(
                "AirPodsParser",
                "inEarData: ${inEarData.sorted()}, newInEarData: ${newInEarData.sorted()}"
            )

            if (newInEarData.sorted() != inEarData.sorted()) {
                if (inEar) {
                    if (!justEnabledA2dp) {
                        MediaController.sendPlay()
                        MediaController.iPausedTheMedia = false
                    }
                } else {
                    MediaController.sendPause()
                }
            }
        }
    }

    private fun registerA2dpConnectionReceiver() {
        val a2dpConnectionStateReceiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == "android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED") {
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED
                    )
                    val previousState = intent.getIntExtra(
                        BluetoothProfile.EXTRA_PREVIOUS_STATE, BluetoothProfile.STATE_DISCONNECTED
                    )
                    val device =
                        intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE)

                    Log.d(
                        "MediaController",
                        "A2DP state changed: $previousState -> $state for device: ${device?.address}"
                    )

                    if (state == BluetoothProfile.STATE_CONNECTED && previousState != BluetoothProfile.STATE_CONNECTED && device?.address == this@AirPodsService.device?.address) {

                        Log.d("MediaController", "A2DP connected, sending play command")
                        MediaController.sendPlay()
                        MediaController.iPausedTheMedia = false

                        context.unregisterReceiver(this)
                    }
                }
            }
        }

        val a2dpIntentFilter =
            IntentFilter("android.bluetooth.a2dp.profile.action.CONNECTION_STATE_CHANGED")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(a2dpConnectionStateReceiver, a2dpIntentFilter, RECEIVER_EXPORTED)
        } else {
            registerReceiver(a2dpConnectionStateReceiver, a2dpIntentFilter)
        }
    }

    private fun initializeConfig() {
        config = ServiceConfig(
            deviceName = sharedPreferences.getString("name", "AirPods") ?: "AirPods",
            earDetectionEnabled = sharedPreferences.getBoolean("automatic_ear_detection", true),
            conversationalAwarenessPauseMusic = sharedPreferences.getBoolean(
                "conversational_awareness_pause_music", false
            ),
            relativeConversationalAwarenessVolume = sharedPreferences.getBoolean(
                "relative_conversational_awareness_volume", true
            ),
            headGestures = sharedPreferences.getBoolean("head_gestures", true),
            disconnectWhenNotWearing = sharedPreferences.getBoolean(
                "disconnect_when_not_wearing", false
            ),
            conversationalAwarenessVolume = sharedPreferences.getInt(
                "conversational_awareness_volume", DEFAULT_CONVERSATION_VOLUME_PERCENT
            ),

            // AirPods state-based takeover
            takeoverWhenDisconnected = sharedPreferences.getBoolean(
                "takeover_when_disconnected", false
            ),
            takeoverWhenIdle = sharedPreferences.getBoolean("takeover_when_idle", false),
            takeoverWhenMusic = sharedPreferences.getBoolean("takeover_when_music", false),
            takeoverWhenCall = sharedPreferences.getBoolean("takeover_when_call", false),

            // Phone state-based takeover
            takeoverWhenRingingCall = sharedPreferences.getBoolean(
                "takeover_when_ringing_call", false
            ),
            takeoverWhenMediaStart = sharedPreferences.getBoolean(
                "takeover_when_media_start", false
            ),

            // Stem actions
            leftSinglePressAction = StemAction.fromString(
                sharedPreferences.getString(
                    "left_single_press_action", "PLAY_PAUSE"
                ) ?: "PLAY_PAUSE"
            )!!,
            rightSinglePressAction = StemAction.fromString(
                sharedPreferences.getString(
                    "right_single_press_action", "PLAY_PAUSE"
                ) ?: "PLAY_PAUSE"
            )!!,

            leftDoublePressAction = StemAction.fromString(
                sharedPreferences.getString(
                    "left_double_press_action", "PREVIOUS_TRACK"
                ) ?: "NEXT_TRACK"
            )!!,
            rightDoublePressAction = StemAction.fromString(
                sharedPreferences.getString(
                    "right_double_press_action", "NEXT_TRACK"
                ) ?: "NEXT_TRACK"
            )!!,

            leftTriplePressAction = StemAction.fromString(
                sharedPreferences.getString(
                    "left_triple_press_action", "PREVIOUS_TRACK"
                ) ?: "PREVIOUS_TRACK"
            )!!,
            rightTriplePressAction = StemAction.fromString(
                sharedPreferences.getString(
                    "right_triple_press_action", "PREVIOUS_TRACK"
                ) ?: "PREVIOUS_TRACK"
            )!!,

            leftLongPressAction = StemAction.fromString(
                sharedPreferences.getString(
                    "left_long_press_action", "CYCLE_NOISE_CONTROL_MODES"
                ) ?: "CYCLE_NOISE_CONTROL_MODES"
            )!!,
            rightLongPressAction = StemAction.fromString(
                sharedPreferences.getString(
                    "right_long_press_action", "DIGITAL_ASSISTANT"
                ) ?: "DIGITAL_ASSISTANT"
            )!!,

            cameraAction = sharedPreferences.getString("camera_action", null)
                ?.let { StemPressType.valueOf(it) },

            // AirPods device information
            airpodsName = sharedPreferences.getString("airpods_name", "") ?: "",
            airpodsModelNumber = sharedPreferences.getString("airpods_model_number", "") ?: "",
            airpodsManufacturer = sharedPreferences.getString("airpods_manufacturer", "") ?: "",
            airpodsSerialNumber = sharedPreferences.getString("airpods_serial_number", "") ?: "",
            airpodsLeftSerialNumber = sharedPreferences.getString("airpods_left_serial_number", "")
                ?: "",
            airpodsRightSerialNumber = sharedPreferences.getString(
                "airpods_right_serial_number", ""
            ) ?: "",
            airpodsVersion1 = sharedPreferences.getString("airpods_version1", "") ?: "",
            airpodsVersion2 = sharedPreferences.getString("airpods_version2", "") ?: "",
            airpodsVersion3 = sharedPreferences.getString("airpods_version3", "") ?: "",
            airpodsHardwareRevision = sharedPreferences.getString("airpods_hardware_revision", "")
                ?: "",
            airpodsUpdaterIdentifier = sharedPreferences.getString("airpods_updater_identifier", "")
                ?: "",

            selfMacAddress = sharedPreferences.getString("self_mac_address", "") ?: ""
        )
    }

    override fun onSharedPreferenceChanged(preferences: SharedPreferences?, key: String?) {
        if (preferences == null || key == null) return

        when (key) {
            ConnectionNotification.ENABLED -> connectionNotification.refresh()
            "name" -> {
                config.deviceName = preferences.getString(key, "AirPods") ?: "AirPods"
                connectionNotification.refresh()
            }
            "mac_address" -> macAddress = preferences.getString(key, "") ?: ""
            "automatic_ear_detection" -> {
                config.earDetectionEnabled = preferences.getBoolean(key, true)
                if (!config.earDetectionEnabled && pausedForWear) {
                    pausedForWear = false
                    connectAudio(device)
                }
            }

            "conversational_awareness_pause_music" -> config.conversationalAwarenessPauseMusic =
                preferences.getBoolean(key, false)

            "relative_conversational_awareness_volume" -> config.relativeConversationalAwarenessVolume =
                preferences.getBoolean(key, true)

            "head_gestures" -> config.headGestures = preferences.getBoolean(key, true)
            "spatial_audio_enabled", SpatialAudioMode.PREFERENCE_KEY -> {
                updateSpatialAudioTracking("setting changed")
                miLinkBridge?.publishState("spatial audio setting changed")
            }
            SpatialAudioPreferences.ENABLED_KEY -> {
                // Settings applies FIXED before publishing a successful enable.
                if (preferences.getBoolean(key, false)) spatialAudioPlatformOffConfirmed = false
                updateSpatialAudioTracking("spatial audio availability changed")
                miLinkBridge?.refreshSpatialAudioCapability("spatial audio availability changed")
            }
            SpatialAudioPreferences.CAPABILITY_KEY -> {
                val spatialPreferences = SpatialAudioPreferences(sharedPreferences)
                if (spatialPreferences.enabled) {
                    // A failed UI command may have partially changed the platform before
                    // publishing its error, so an earlier OFF confirmation no longer applies.
                    spatialAudioPlatformOffConfirmed = false
                }
                if (spatialPreferences.enabled || spatialAudioPlatformTouched) {
                    updateSpatialAudioTracking("spatial audio capability changed")
                }
                miLinkBridge?.refreshSpatialAudioCapability("spatial audio capability changed")
            }
            "disconnect_when_not_wearing" -> {
                config.disconnectWhenNotWearing = preferences.getBoolean(key, false)
                if (!config.disconnectWhenNotWearing && pausedForWear) {
                    pausedForWear = false
                    connectAudio(device)
                }
            }

            "conversational_awareness_volume" -> config.conversationalAwarenessVolume =
                preferences.getInt(key, DEFAULT_CONVERSATION_VOLUME_PERCENT)

            // AirPods state-based takeover
            "takeover_when_disconnected" -> config.takeoverWhenDisconnected =
                preferences.getBoolean(key, false)

            "takeover_when_idle" -> config.takeoverWhenIdle = preferences.getBoolean(key, true)
            "takeover_when_music" -> config.takeoverWhenMusic = preferences.getBoolean(key, false)
            "takeover_when_call" -> config.takeoverWhenCall = preferences.getBoolean(key, true)

            // Phone state-based takeover
            "takeover_when_ringing_call" -> config.takeoverWhenRingingCall =
                preferences.getBoolean(key, true)

            "takeover_when_media_start" -> config.takeoverWhenMediaStart =
                preferences.getBoolean(key, true)

            "left_single_press_action" -> {
                config.leftSinglePressAction = StemAction.fromString(
                    preferences.getString(key, "PLAY_PAUSE") ?: "PLAY_PAUSE"
                )!!
                setupStemActions()
            }

            "right_single_press_action" -> {
                config.rightSinglePressAction = StemAction.fromString(
                    preferences.getString(key, "PLAY_PAUSE") ?: "PLAY_PAUSE"
                )!!
                setupStemActions()
            }

            "left_double_press_action" -> {
                config.leftDoublePressAction = StemAction.fromString(
                    preferences.getString(key, "PREVIOUS_TRACK") ?: "PREVIOUS_TRACK"
                )!!
                setupStemActions()
            }

            "right_double_press_action" -> {
                config.rightDoublePressAction = StemAction.fromString(
                    preferences.getString(key, "NEXT_TRACK") ?: "NEXT_TRACK"
                )!!
                setupStemActions()
            }

            "left_triple_press_action" -> {
                config.leftTriplePressAction = StemAction.fromString(
                    preferences.getString(key, "PREVIOUS_TRACK") ?: "PREVIOUS_TRACK"
                )!!
                setupStemActions()
            }

            "right_triple_press_action" -> {
                config.rightTriplePressAction = StemAction.fromString(
                    preferences.getString(key, "PREVIOUS_TRACK") ?: "PREVIOUS_TRACK"
                )!!
                setupStemActions()
            }

            "left_long_press_action" -> {
                config.leftLongPressAction = StemAction.fromString(
                    preferences.getString(key, "CYCLE_NOISE_CONTROL_MODES")
                        ?: "CYCLE_NOISE_CONTROL_MODES"
                )!!
                setupStemActions()
            }

            "right_long_press_action" -> {
                config.rightLongPressAction = StemAction.fromString(
                    preferences.getString(key, "DIGITAL_ASSISTANT") ?: "DIGITAL_ASSISTANT"
                )!!
                setupStemActions()
            }

            "camera_action" -> config.cameraAction =
                preferences.getString(key, null)?.let { StemPressType.valueOf(it) }

            // AirPods device information
            "airpods_name" -> config.airpodsName = preferences.getString(key, "") ?: ""
            "airpods_model_number" -> config.airpodsModelNumber =
                preferences.getString(key, "") ?: ""

            "airpods_manufacturer" -> config.airpodsManufacturer =
                preferences.getString(key, "") ?: ""

            "airpods_serial_number" -> config.airpodsSerialNumber =
                preferences.getString(key, "") ?: ""

            "airpods_left_serial_number" -> config.airpodsLeftSerialNumber =
                preferences.getString(key, "") ?: ""

            "airpods_right_serial_number" -> config.airpodsRightSerialNumber =
                preferences.getString(key, "") ?: ""

            "airpods_version1" -> config.airpodsVersion1 = preferences.getString(key, "") ?: ""
            "airpods_version2" -> config.airpodsVersion2 = preferences.getString(key, "") ?: ""
            "airpods_version3" -> config.airpodsVersion3 = preferences.getString(key, "") ?: ""
            "airpods_hardware_revision" -> config.airpodsHardwareRevision =
                preferences.getString(key, "") ?: ""

            "airpods_updater_identifier" -> config.airpodsUpdaterIdentifier =
                preferences.getString(key, "") ?: ""

            "self_mac_address" -> config.selfMacAddress = preferences.getString(key, "") ?: ""
        }
    }

    fun clearLogs() {
        packetLogRepository.clear()
    }

    private var blockedAtCreation = false

    override fun onBind(intent: Intent?): IBinder? {
        if (blockedAtCreation) return null
        return LocalBinder()
    }

    private var gestureDetector: GestureDetector? = null
    private var isInCall = false
    private var callNumber: String? = null

    private fun initGestureDetector() {
        if (gestureDetector == null) {
            gestureDetector = GestureDetector(this)
        }
    }

    //    var isConnectedLocally = false
    @Volatile var device: BluetoothDevice? = null

    private lateinit var earReceiver: BroadcastReceiver

    private fun confirmedListeningMode(): Int? =
        aacpManager.getConfirmedControlCommandStates()[AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE]
            ?.firstOrNull()?.toInt()

    private fun readConnectionCard(): ConnectionCard? {
        return aacpSessions.readSnapshot { connection ->
            if (BluetoothConnectionManager.aacpSocket?.isConnected != true) return@readSnapshot null
            ConnectionCard.from(
                connection,
                sharedPreferences.getString("name", null).orEmpty(),
                airpodsInstance?.model,
                getBatteryForCurrentSession(),
                confirmedListeningMode(),
            )
        }
    }

    private fun switchConnectionMode(card: ConnectionCard) {
        val target = card.target ?: return
        audioFeatureScope.launch(Dispatchers.IO) {
            withControlSession(card.connection) {
                if (!sharedPreferences.getBoolean(ConnectionNotification.ENABLED, false)) return@withControlSession
                val currentTarget = ConnectionCard.switchTarget(
                    confirmedListeningMode(), airpodsInstance?.model?.capabilities.orEmpty()
                )
                if (currentTarget == target) sendListeningMode(target.ordinal + 1)
            }
        }
    }

    private fun sendListeningMode(mode: Int) = aacpManager.sendControlCommand(
        AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE.value,
        byteArrayOf(mode.toByte()),
    )

    fun sendANCBroadcast() {
        sendBroadcast(Intent(AirPodsNotifications.ANC_DATA).apply {
            putExtra("data", ancNotification.status)
            setPackage(packageName)
        })
        connectionNotification.refresh()
        miLinkBridge?.publishState("ANC status changed")
    }

    fun sendBatteryBroadcast() {
        device?.let { publishMetadata(it, batteryMetadata(batteryNotification.getBattery()), battery = true) }
        sendBroadcast(Intent(AirPodsNotifications.BATTERY_DATA).apply {
            putParcelableArrayListExtra("data", ArrayList(batteryNotification.getBattery()))
            setPackage(packageName)
        })
        connectionNotification.refresh()
        miLinkBridge?.publishState("battery status changed")
    }

    @SuppressLint("MissingPermission")
    private fun initializeMiLinkBridge() {
        val transport = AndroidMiLinkBridgeTransport(this)
        miLinkBridge = MiLinkAirPodsBridge(
            stateSource = MiLinkAirPodsStateSource {
                aacpSessions.readSnapshot { connection ->
                    val currentDevice = device
                    val listeningMode = AACPManager.Companion.ControlCommandIdentifiers.LISTENING_MODE
                    // Use the saved value for display until this device reports its current mode.
                    val reportedMode = confirmedListeningMode()
                    val savedMode = if (reportedMode == null && connection.connected) {
                        settingsSnapshotStore.load(connection.deviceAddress.orEmpty())
                            ?.controls?.get(listeningMode)?.firstOrNull()?.toInt()
                    } else null
                    val address = currentDevice?.address ?: macAddress
                    val savedModelAddress = sharedPreferences.getString("airpods_model_address", "").orEmpty()
                    val modelNumber = airpodsInstance?.actualModelNumber?.takeIf { it.isNotBlank() }
                        ?: config.airpodsModelNumber.takeIf {
                            it.isNotBlank() && address.isNotBlank() &&
                                address.equals(savedModelAddress, ignoreCase = true)
                        }.orEmpty()
                    MiLinkAirPodsState(
                        address = address,
                        name = sharedPreferences.getString("name", currentDevice?.name ?: "AirPods") ?: "AirPods",
                        connection = connection,
                        connected = currentDevice != null &&
                            BluetoothConnectionManager.aacpSocket?.isConnected == true,
                        batteries = getBatteryForCurrentSession(),
                        ancMode = reportedMode ?: savedMode ?: ancNotification.status,
                        spatialAudioMode = SpatialAudioMode.fromPreferences(sharedPreferences),
                        modelNumber = modelNumber,
                    )
                }
            },
            controls = object : MiLinkAirPodsControls {
                override fun setAncMode(connection: AacpConnectionSnapshot, mode: Int): Boolean =
                    withControlSession(connection) { sendListeningMode(mode) } ?: false

                override fun setSpatialAudioMode(
                    connection: AacpConnectionSnapshot,
                    mode: SpatialAudioMode,
                ): SpatialAudioChange = withControlSession(connection) {
                    if (!SpatialAudioPreferences(sharedPreferences).enabled) {
                        return@withControlSession SpatialAudioChange.REJECTED
                    }
                    val previousMode = SpatialAudioMode.fromPreferences(sharedPreferences)
                    sharedPreferences.edit {
                        putString(SpatialAudioMode.PREFERENCE_KEY, mode.preferenceValue)
                        remove(SpatialAudioPreferences.MODE_ERROR_KEY)
                    }
                    if (previousMode == mode) {
                        updateSpatialAudioTracking("MiLink selected current spatial mode")
                        SpatialAudioChange.UNCHANGED
                    } else {
                        SpatialAudioChange.CHANGED
                    }
                } ?: SpatialAudioChange.REJECTED
            },
            transport = transport,
            token = transport::getToken,
            querySpatialAudio = { SpatialAudioPreferences(sharedPreferences).asRootState() },
            spatialAudioEnabled = { SpatialAudioPreferences(sharedPreferences).enabled },
        ).also { it.start() }
    }

    /** A validated request must still belong to the same socket generation when it executes. */
    @SuppressLint("MissingPermission")
    private fun <T> withControlSession(
        expected: AacpConnectionSnapshot,
        action: () -> T,
    ): T? {
        val socket = aacpSessions.currentKey() ?: return null
        return aacpSessions.withCurrent(socket, expected.generation) {
            if (!expected.connected || !socket.isConnected ||
                BluetoothConnectionManager.aacpSocket !== socket ||
                !device?.address.equals(expected.deviceAddress, ignoreCase = true)
            ) null else action()
        }
    }

    fun handleIncomingCall() {
        if (isInCall) return
        if (config.headGestures) {
            initGestureDetector()
            startHeadTracking()
            gestureDetector?.startDetection { accepted ->
                if (accepted) {
                    answerCall()
                    handleIncomingCallOnceConnected = false
                } else {
                    rejectCall()
                    handleIncomingCallOnceConnected = false
                }
            }

        }
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    suspend fun testHeadGestures(): Boolean {
        return suspendCancellableCoroutine { continuation ->
            gestureDetector?.startDetection(doNotStop = true) { accepted ->
                if (continuation.isActive) {
                    continuation.resume(accepted) { _, _, _ ->
                        gestureDetector?.stopDetection()
                    }
                }
            }
        }
    }

    private fun answerCall() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val telecomManager = getSystemService(TELECOM_SERVICE) as TelecomManager
                if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                    telecomManager.acceptRingingCall() // TODO: Switch to InCallService (needs CDM association)
                }
            } else {
                val telephonyService = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
                val telephonyClass = Class.forName(telephonyService.javaClass.name)
                val method = telephonyClass.getDeclaredMethod("getITelephony")
                method.isAccessible = true
                val telephonyInterface = method.invoke(telephonyService)
                val answerCallMethod =
                    telephonyInterface.javaClass.getDeclaredMethod("answerRingingCall")
                answerCallMethod.invoke(telephonyInterface)
            }

            sendToast("已通过头部手势接听电话")
        } catch (e: Exception) {
            e.printStackTrace()
            sendToast("接听失败，请在手机上接听。")
        }
    }

    private fun rejectCall() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val telecomManager = getSystemService(TELECOM_SERVICE) as TelecomManager
                if (checkSelfPermission(Manifest.permission.ANSWER_PHONE_CALLS) == PackageManager.PERMISSION_GRANTED) {
                    telecomManager.endCall() // TODO: Switch to InCallService (needs CDM association)
                }
            } else {
                val telephonyService = getSystemService(TELEPHONY_SERVICE) as TelephonyManager
                val telephonyClass = Class.forName(telephonyService.javaClass.name)
                val method = telephonyClass.getDeclaredMethod("getITelephony")
                method.isAccessible = true
                val telephonyInterface = method.invoke(telephonyService)
                val endCallMethod = telephonyInterface.javaClass.getDeclaredMethod("endCall")
                endCallMethod.invoke(telephonyInterface)
            }

            sendToast("已通过头部手势拒接电话")
        } catch (e: Exception) {
            e.printStackTrace()
            sendToast("拒接失败，请在手机上操作。")
        }
    }

    fun sendToast(message: String) {
        Handler(Looper.getMainLooper()).post {
            Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun processHeadTrackingData(data: ByteArray) {
        val horizontal = ByteBuffer.wrap(data, 51, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
        val vertical = ByteBuffer.wrap(data, 53, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
        try {
            gestureDetector?.processHeadOrientation(horizontal, vertical)
        } catch (e: Exception) {
            Log.w(TAG, "gesture detector on ${data.toHexString()}: ${e.message}")
        }
    }

    private lateinit var connectionReceiver: BroadcastReceiver

    private fun resToUri(resId: Int): Uri? {
        return try {
            Uri.Builder().scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
                .authority("io.github.n0rthisle.applepods")
                .appendPath(applicationContext.resources.getResourceTypeName(resId))
                .appendPath(applicationContext.resources.getResourceEntryName(resId)).build()
        } catch (_: Resources.NotFoundException) {
            null
        }
    }

    private fun setMetadatas(d: BluetoothDevice) {
        if (!d.address.equals(sharedPreferences.getString("airpods_model_address", ""), true)) return
        val model = airpodsInstance?.model ?: return
        val fields = buildMap {
            put(d.METADATA_MODEL_NAME, model.name)
            put(d.METADATA_DEVICE_TYPE, if (model is AirPodsMax) "Default" else d.DEVICE_TYPE_UNTETHERED_HEADSET)
            put(d.METADATA_MANUFACTURER_NAME, model.manufacturer)
            put(d.METADATA_COMPANION_APP, packageName)
            resToUri(model.budCaseRes)?.let { put(d.METADATA_MAIN_ICON, it.toString()) }
            if (model is AirPodsMax) return@buildMap
            resToUri(model.caseRes)?.let { put(d.METADATA_UNTETHERED_CASE_ICON, it.toString()) }
            resToUri(model.rightBudsRes)?.let { put(d.METADATA_UNTETHERED_RIGHT_ICON, it.toString()) }
            resToUri(model.leftBudsRes)?.let { put(d.METADATA_UNTETHERED_LEFT_ICON, it.toString()) }
            put(d.METADATA_UNTETHERED_CASE_LOW_BATTERY_THRESHOLD, "20")
            put(d.METADATA_UNTETHERED_LEFT_LOW_BATTERY_THRESHOLD, "20")
            put(d.METADATA_UNTETHERED_RIGHT_LOW_BATTERY_THRESHOLD, "20")
        }
        publishMetadata(d, fields, battery = false)
    }

    private fun publishMetadata(target: BluetoothDevice, fields: Map<Int, String>, battery: Boolean) {
        if (fields.isEmpty()) return
        val session = aacpConnectionState.value
        val snapshot = target.address to fields
        val batterySnapshot = Triple(target.address, session.generation, fields)
        val revision = if (battery) batteryRevision.incrementAndGet() else 0
        audioFeatureScope.launch(Dispatchers.IO) {
            metadataLock.withLock {
                if (battery) {
                    if (revision != batteryRevision.get() || session != aacpConnectionState.value ||
                        target != device || batterySnapshot == lastBattery) return@withLock
                } else if (snapshot == lastMetadata ||
                    target.address != sharedPreferences.getString("airpods_model_address", "")
                ) return@withLock
                if (rootBluetooth.publish(target.address, fields)) {
                    if (battery) lastBattery = batterySnapshot else lastMetadata = snapshot
                }
            }
        }
    }

    private fun showPendingNativeConnectionPopup(session: AacpConnectionSnapshot, sampledAt: Long) {
        val pending = pendingNativePopup ?: return
        if (SystemClock.elapsedRealtime() - pending.connectedAt > NATIVE_CONNECTION_POPUP_TIMEOUT_MILLIS) {
            pendingNativePopup = null
            return
        }
        if (sampledAt < pending.connectedAt || !session.connected || session != aacpConnectionState.value ||
            !pending.address.equals(session.deviceAddress, ignoreCase = true)
        ) return
        val island = ConnectionIsland.enabled(sharedPreferences)
        val bottom = nativeBottomPopupEnabled()
        if (!island && !bottom) {
            pendingNativePopup = null
            return
        }
        if (NativePopupPreview.request(this, pending.surface, island, bottom)) {
            if (pending.surface == NativePopupPreview.Surface.AUTOMATIC) nativePopupRequested = true
            pendingNativePopup = null
        }
    }

    private fun nativeConnectionPopupsEnabled(): Boolean =
        ConnectionIsland.enabled(sharedPreferences) || nativeBottomPopupEnabled()

    private fun nativeBottomPopupEnabled(): Boolean = runCatching {
        XposedRemotePrefProvider.create().getBoolean(PREFERENCE_NATIVE_CONNECTION_POPUPS, false)
    }.getOrDefault(false)

    private fun onNativePopupAudioState(address: String, profile: Int, state: Int) {
        if (state == BluetoothProfile.STATE_DISCONNECTED) {
            if (nativePopupAudioAddress != address || !nativePopupAudioProfiles.remove(profile)) return
            if (nativePopupAudioProfiles.isEmpty()) {
                pendingNativePopup = null
                nativePopupRequested = false
            }
            return
        }
        if (state != BluetoothProfile.STATE_CONNECTED || !nativeConnectionPopupsEnabled()) return
        if (nativePopupAudioAddress != address) {
            nativePopupAudioAddress = address
            nativePopupAudioProfiles.clear()
            if (pendingNativePopup?.address != address) pendingNativePopup = null
            nativePopupRequested = false
        }
        if (!nativePopupAudioProfiles.add(profile)) return
        val now = SystemClock.elapsedRealtime()
        val surface = if (nativePopupRequested) NativePopupPreview.Surface.UPDATE else NativePopupPreview.Surface.AUTOMATIC
        pendingNativePopup = PendingNativePopup(address, now, surface)
        showPendingNativeConnectionPopup(aacpConnectionState.value, now)
    }

    @Suppress("ClassName")
    private val bluetoothReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(context: Context?, intent: Intent) {
            val bluetoothDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(
                    "android.bluetooth.device.extra.DEVICE", BluetoothDevice::class.java
                )
            } else {
                intent.getParcelableExtra("android.bluetooth.device.extra.DEVICE") as BluetoothDevice?
            }
            val action = intent.action
            val context = context?.applicationContext
            val name = context?.getSharedPreferences("settings", MODE_PRIVATE)
                ?.getString("name", bluetoothDevice?.name)
            if (bluetoothDevice != null && !action.isNullOrEmpty()) {
                Log.d(TAG, "Received bluetooth connection broadcast: action=$action")
                val uuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")

                if (BluetoothHeadset.ACTION_AUDIO_STATE_CHANGED == action) {
                    val airPodsMac = this@AirPodsService.device?.address ?: macAddress
                    if (bluetoothDevice.address.equals(airPodsMac, ignoreCase = true)) {
                        val previous = intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                        val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1)
                        traceConnectionEvent("hfp_audio_state_changed", "previous=$previous state=$state inCall=$isInCall")
                    }
                } else if (BluetoothDevice.ACTION_ACL_CONNECTED == action) {
                    val identifiedAirPods = bluetoothDevice.uuids?.contains(uuid) == true
                    val savedAddress = device?.address ?: macAddress
                    val transport = intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO)
                    val newAirPodsLink = transport != BluetoothDevice.TRANSPORT_LE &&
                        (identifiedAirPods || bluetoothDevice.address.equals(savedAddress, ignoreCase = true))
                    if (newAirPodsLink && nativeConnectionPopupsEnabled()) {
                        nativePopupAudioAddress = bluetoothDevice.address
                        nativePopupAudioProfiles.clear()
                        nativePopupRequested = false
                        pendingNativePopup = PendingNativePopup(bluetoothDevice.address, SystemClock.elapsedRealtime())
                    }
                    if (identifiedAirPods) {
                        val intent = Intent(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED).setPackage(packageName)
                        intent.putExtra("name", name)
                        intent.putExtra("device", bluetoothDevice)
                        context?.sendBroadcast(intent)
                    } else {
                        bluetoothDevice.fetchUuidsWithSdp()
                    }
                } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED == action) {
                    val transport = intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO)
                    if (transport != BluetoothDevice.TRANSPORT_LE &&
                        bluetoothDevice.address.equals(nativePopupAudioAddress, ignoreCase = true)
                    ) {
                        pendingNativePopup = null
                        nativePopupAudioAddress = null
                        nativePopupAudioProfiles.clear()
                        nativePopupRequested = false
                    }
                } else if ("android.bluetooth.device.action.UUID" == action) {
                    val savedMac = context?.getSharedPreferences("settings", MODE_PRIVATE)
                        ?.getString("mac_address", "") ?: ""
                    val matchedByMac = savedMac.isNotEmpty() && bluetoothDevice.address == savedMac
                    val matchedByUuid = bluetoothDevice.uuids?.contains(uuid) == true
                    if (matchedByUuid || matchedByMac) {
                        val intent = Intent(AirPodsNotifications.AIRPODS_CONNECTION_DETECTED).setPackage(packageName)
                        intent.putExtra("name", name)
                        intent.putExtra("device", bluetoothDevice)
                        context?.sendBroadcast(intent)
                    }
                } else if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED == action) {
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE,
                        BluetoothProfile.STATE_DISCONNECTED
                    )
                    val airPodsMac = this@AirPodsService.device?.address ?: macAddress
                    val isCurrentAirPods = airPodsMac.isNotEmpty() &&
                        bluetoothDevice.address.equals(airPodsMac, ignoreCase = true)
                    if (isCurrentAirPods) lastAudioRequest = null
                    if (isCurrentAirPods && state == BluetoothProfile.STATE_CONNECTED) {
                        if (!earbudConnectionPolicy.canConnectControl) {
                            disconnectAudio(bluetoothDevice, EARBUDS_UNAVAILABLE_REASON)
                        } else {
                            onNativePopupAudioState(bluetoothDevice.address, BluetoothProfile.A2DP, state)
                            refreshCurrentA2dpPlaybackState("AirPods A2DP connected")
                        }
                    } else if (isCurrentAirPods && state == BluetoothProfile.STATE_DISCONNECTED) {
                        onNativePopupAudioState(bluetoothDevice.address, BluetoothProfile.A2DP, state)
                        isAirPodsA2dpPlaying = false
                        reportSmartRoutingPlayback()
                        cancelPendingAirPodsAbsoluteVolumeResync("AirPods A2DP disconnected")
                        updateSpatialAudioTracking("AirPods A2DP disconnected")
                    }
                } else if (BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED == action) {
                    val state = intent.getIntExtra(BluetoothProfile.EXTRA_STATE, BluetoothProfile.STATE_DISCONNECTED)
                    val currentAddress = this@AirPodsService.device?.address ?: macAddress
                    if (bluetoothDevice.address.equals(currentAddress, ignoreCase = true)) {
                        lastAudioRequest = null
                        headsetAddress = bluetoothDevice.address.takeIf { state == BluetoothProfile.STATE_CONNECTED }
                        if (state == BluetoothProfile.STATE_CONNECTED && !earbudConnectionPolicy.canConnectControl) {
                            disconnectAudio(bluetoothDevice, EARBUDS_UNAVAILABLE_REASON)
                        } else {
                            onNativePopupAudioState(bluetoothDevice.address, BluetoothProfile.HEADSET, state)
                        }
                    }
                } else if (BluetoothA2dp.ACTION_PLAYING_STATE_CHANGED == action) {
                    val state = intent.getIntExtra(
                        BluetoothProfile.EXTRA_STATE, BluetoothA2dp.STATE_NOT_PLAYING
                    )
                    val airPodsMac = this@AirPodsService.device?.address ?: macAddress
                    val isCurrentAirPods = airPodsMac.isNotEmpty() &&
                        bluetoothDevice.address.equals(airPodsMac, ignoreCase = true)
                    if (isCurrentAirPods && state == BluetoothA2dp.STATE_PLAYING) {
                        isAirPodsA2dpPlaying = true
                        val localPlayback = aacpSessions.readSnapshot {
                            val allowed = claimReportedA2dpPlayback()
                            reportSmartRoutingPlayback()
                            allowed
                        }
                        if (!localPlayback) return
                        refreshAacpControlSession("local AirPods A2DP playback started")
                        // Smart routing can emit a transient PLAYING state before
                        // the AirPods have accepted this phone's AVRCP ownership.
                        // Give the AACP ownership/source response the first chance
                        // to trigger a direct resend, then use this as a fallback.
                        scheduleAirPodsAbsoluteVolumeResync(
                            "A2DP playback started",
                            A2DP_DIRECT_VOLUME_RESYNC_DELAY_MS
                        )
                        if (SpatialAudioMode.fromPreferences(sharedPreferences) ==
                            SpatialAudioMode.HEAD_TRACKED
                        ) {
                            Handler(Looper.getMainLooper()).postDelayed({
                                updateSpatialAudioTracking("A2DP playback started")
                            }, 300)
                        }
                    } else if (isCurrentAirPods && state == BluetoothA2dp.STATE_NOT_PLAYING) {
                        isAirPodsA2dpPlaying = false
                        reportSmartRoutingPlayback()
                        prewarmAirPodsAbsoluteVolumeResync("AirPods A2DP stopped")
                        cancelPendingAirPodsAbsoluteVolumeResync("AirPods A2DP stopped")
                        updateSpatialAudioTracking("A2DP playback stopped")
                    }
                }
            }
        }
    }

    val externalBroadcastFilter = IntentFilter().apply {
        addAction("io.github.n0rthisle.applepods.SET_ANC_MODE")
        addAction("io.github.n0rthisle.applepods.CONVO_DETECT")
        addAction(KeepHeartRateBridge.ACTION_STATE_REQUEST)
        addAction(KeepHeartRateBridge.ACTION_HEART_RATE_LEASE)
    }
    var externalBroadcastReceiver: BroadcastReceiver? = null

    @SuppressLint("InlinedApi", "MissingPermission", "UnspecifiedRegisterReceiverFlag")
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        io.github.n0rthisle.applepods.utils.ProcessLifecycleTrace.record("airpods_service_start",
            "action=${intent?.action} nullIntent=${intent == null} flags=$flags startId=$startId blocked=$blockedAtCreation")
        if (blockedAtCreation) {
            stopSelf()
            return START_NOT_STICKY
        }
        Log.d(TAG, "Service started with intent action: ${intent?.action}")

        when (intent?.action) {
            ACTION_HEART_RATE_PROBE_START -> setHeartRateMonitoringEnabled(true)
            ACTION_HEART_RATE_PROBE_STOP -> setHeartRateMonitoringEnabled(false)
            ACTION_HEART_RATE_PROBE_STATUS -> logHeartRateProbeStatus("requested")
        }

        return START_STICKY
    }

    @SuppressLint("MissingPermission")
    fun takeOver(takingOverFor: String) {
        audioFeatureScope.launch {
            val forCall = takingOverFor == "call"
            val triggerEnabled = when (takingOverFor) {
                "music" -> config.takeoverWhenMediaStart
                "call" -> config.takeoverWhenRingingCall
                else -> return@launch
            }
            if (!XposedRemotePrefProvider.create().getBoolean("vendor_id_hook", false) ||
                !triggerEnabled || disconnectedBecauseReversed ||
                config.bleOnlyMode || !earbudConnectionPolicy.canConnectAudio
            ) return@launch

            val target = currentOrSavedAirPodsDevice() ?: return@launch
            val initialSession = aacpConnectionState.value
            val connected = initialSession.connected && BluetoothConnectionManager.aacpSocket?.isConnected == true
            val proximity = bleManager.getMostRecentStatus()
            val connectionState = proximity?.connectionState
            if (connected) {
                if (!initialSession.deviceAddress.equals(target.address, ignoreCase = true)) return@launch
                val source = aacpManager.audioSource
                val remoteSource = source != null &&
                    source.type != AACPManager.Companion.AudioSourceType.NONE &&
                    !source.mac.equals(localMac, ignoreCase = true)
                val alreadyRouted = if (forCall) headsetAddress == target.address else isAirPodsMediaRoute(target.address)
                if (aacpManager.owns && !smartRoutingPlayback.yieldedToPeer && !remoteSource && alreadyRouted) {
                    return@launch
                }
            } else {
                if (proximity?.isLeftInEar == false && proximity.isRightInEar == false) return@launch
                val shouldConnect = when (connectionState) {
                    BLE_CONNECTION_STATE_DISCONNECTED -> config.takeoverWhenDisconnected
                    "Idle" -> config.takeoverWhenIdle
                    "Music" -> config.takeoverWhenMusic
                    "Call", "Ringing", "Hanging Up" -> config.takeoverWhenCall
                    else -> false
                }
                if (!shouldConnect || !earbudConnectionPolicy.canConnectControl) return@launch
            }

            val previous = smartRoutingTakeoverJob
            if (previous?.isActive == true && (smartRoutingTakeoverForCall || !forCall)) return@launch
            val request = coroutineContext.job
            smartRoutingTakeoverJob = request
            smartRoutingTakeoverForCall = forCall
            var acquired = false
            var claimedSession: AacpConnectionSnapshot? = null
            try {
                previous?.cancelAndJoin()
                if (forCall && !connected) handleIncomingCallOnceConnected = true

                acquired = runSmartRoutingTakeover(
                    timeoutMillis = SMART_ROUTING_TAKEOVER_TIMEOUT_MS,
                    mediaRouteReady = { isAirPodsMediaRoute(target.address) },
                    pausePlayback = { !forCall && MediaController.pauseForTakeover() },
                    finishPlayback = { routed ->
                        aacpSessions.readSnapshot { current ->
                            MediaController.finishTakeoverPause(
                                routed && claimedSession == current && canUseSmartRoutingSession(current) &&
                                    !smartRoutingPlayback.yieldedToPeer
                            )
                        }
                    },
                ) attempt@{
                    if (!connected) {
                        awaitSmartRoutingAacp {
                            val connectionRequest = coroutineContext.job
                            val adapter = getSystemService(BluetoothManager::class.java).adapter
                            connectToSocket(adapter, target, requestActive = { connectionRequest.isActive })
                        }
                    }
                    val session = aacpConnectionState.value
                    if (!session.deviceAddress.equals(target.address, ignoreCase = true) ||
                        (connected && session != initialSession) || !canUseSmartRoutingSession(session)
                    ) return@attempt false

                    if (!connected && connectionState != BLE_CONNECTION_STATE_DISCONNECTED && localMac.isNotBlank()) {
                        // The peer list can arrive after the initial AACP handshake.
                        withTimeoutOrNull(SMART_ROUTING_PEER_TIMEOUT_MS) {
                            while (canUseSmartRoutingSession(session) && aacpManager.connectedDevices.none {
                                !it.mac.equals(localMac, ignoreCase = true)
                            }) delay(100)
                        }
                    }
                    if (!claimSmartRoutingOwnership(session, streamingState = !forCall)) return@attempt false

                    claimedSession = session
                    val takeover = coroutineContext.job
                    if (forCall || !isAirPodsMediaRoute(target.address)) {
                        connectAudio(target) {
                            !takeover.isCancelled && aacpSessions.readSnapshot {
                                !smartRoutingPlayback.yieldedToPeer && canUseSmartRoutingSession(session)
                            }
                        }
                    }
                    if (forCall) {
                        // HFP may already have connected before the service registered its receiver.
                        if (headsetAddress != target.address &&
                            withContext(Dispatchers.IO) { rootBluetooth.headsetConnected(target.address) }
                        ) return@attempt canUseSmartRoutingSession(session)
                        while (canUseSmartRoutingSession(session) && headsetAddress != target.address) delay(100)
                        return@attempt canUseSmartRoutingSession(session) && headsetAddress == target.address
                    }

                    val heldForRoute = MediaController.pausedWhileTakingOver
                    if (connected && !heldForRoute) delay(500)
                    while (canUseSmartRoutingSession(session) && !isAirPodsMediaRoute(target.address)) {
                        delay(100)
                    }
                    if (!canUseSmartRoutingSession(session)) return@attempt false
                    if (connected && !heldForRoute) {
                        resumeSmartRoutingPlayback(session)
                        // The switch can briefly pause the player again after A2DP becomes available.
                        delay(1_000)
                        if (!canUseSmartRoutingSession(session) || !isAirPodsMediaRoute(target.address)) {
                            return@attempt false
                        }
                        resumeSmartRoutingPlayback(session, retry = true)
                    }
                    true
                }
                if (!acquired) Log.w(TAG, "Smart Routing takeover did not reach the AirPods audio route")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Log.w(TAG, "Smart Routing takeover failed", error)
            } finally {
                if (forCall && !acquired) handleIncomingCallOnceConnected = false
                if (smartRoutingTakeoverJob === request) {
                    smartRoutingTakeoverJob = null
                    smartRoutingTakeoverForCall = false
                    reportSmartRoutingPlayback()
                }
            }
        }
    }

    private suspend fun <T> awaitSmartRoutingAacp(action: suspend CoroutineScope.() -> T): T {
        // A blocking Bluetooth socket operation cannot hold up playback cleanup on timeout.
        val operation = audioFeatureScope.async(Dispatchers.IO, block = action)
        try {
            return operation.await()
        } finally {
            operation.cancel()
        }
    }

    private suspend fun claimSmartRoutingOwnership(
        session: AacpConnectionSnapshot,
        streamingState: Boolean,
    ): Boolean = awaitSmartRoutingAacp {
        val request = coroutineContext.job
        aacpSessions.readSnapshot { current ->
            if (current != session || !canUseSmartRoutingSession(session)) return@readSnapshot false
            request.ensureActive()
            if (!aacpManager.sendControlCommand(
                    AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value, 1
                )
            ) return@readSnapshot false
            smartRoutingPlayback.onLocalTakeoverRequested()
            if (localMac.isNotBlank()) {
                request.ensureActive()
                aacpManager.sendMediaInformation(localMac, streamingState)
                aacpManager.sendSmartRoutingShowUI(localMac)
                aacpManager.sendHijackRequest(localMac)
            }
            true
        }
    }

    private fun resumeSmartRoutingPlayback(session: AacpConnectionSnapshot, retry: Boolean = false) {
        aacpSessions.readSnapshot {
            if (canUseSmartRoutingSession(session) && !smartRoutingPlayback.yieldedToPeer &&
                (!retry || smartRoutingPlayback.canClaimFromA2dp) &&
                session.deviceAddress?.let(::isAirPodsMediaRoute) == true &&
                !MediaController.getMusicActive()
            ) {
                MediaController.sendPlay(force = true)
            }
        }
    }

    private fun claimReportedA2dpPlayback(): Boolean {
        if (!smartRoutingPlayback.canClaimFromA2dp) return false
        remoteStreamingDevices.clear()
        if (!aacpManager.owns) {
            Log.d(TAG, "Local AirPods A2DP started playing; reclaiming AACP control")
            aacpManager.sendControlCommand(
                AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value,
                byteArrayOf(1)
            )
        }
        return true
    }

    internal fun reportSmartRoutingPlayback() {
        aacpSessions.readSnapshot { connection ->
            if (connection.connected && localMac.isNotBlank()) {
                val streaming = isLocalAirPodsStreaming()
                if (!streaming && !smartRoutingPlayback.yieldedToPeer &&
                    smartRoutingTakeoverJob?.isActive == true
                ) return@readSnapshot
                aacpManager.sendMediaInformation(localMac, streamingState = streaming)
            }
        }
    }

    private fun isLocalAirPodsStreaming(): Boolean =
        smartRoutingPlayback.isStreaming(isAirPodsA2dpPlaying, MediaController.getMusicActive()) {
            aacpConnectionState.value.deviceAddress?.let(::isAirPodsMediaRoute) == true
        }

    private fun canUseSmartRoutingSession(session: AacpConnectionSnapshot): Boolean =
        session.connected && aacpConnectionState.value == session &&
            BluetoothConnectionManager.aacpSocket?.isConnected == true &&
            !disconnectedBecauseReversed && earbudConnectionPolicy.canConnectAudio

    private fun isAirPodsMediaRoute(address: String): Boolean = try {
        val outputs = getSystemService(AudioManager::class.java).getAudioDevicesForAttributes(MEDIA_AUDIO_ATTRIBUTES)
        outputs.isNotEmpty() && outputs.all {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP && it.address.equals(address, ignoreCase = true)
        }
    } catch (error: RuntimeException) {
        Log.w(TAG, "Unable to verify AirPods media route", error)
        false
    }

    private fun refreshAacpControlSession(reason: String) {
        val now = SystemClock.elapsedRealtime()
        synchronized(aacpControlRefreshLock) {
            if (now - lastAacpControlRefreshAt < 2_000L) {
                Log.d(TAG, "Skipping duplicate AACP control refresh: $reason")
                return
            }
            lastAacpControlRefreshAt = now
        }

        CoroutineScope(Dispatchers.IO).launch {
            delay(350)
            if (BluetoothConnectionManager.aacpSocket?.isConnected != true) {
                Log.w(TAG, "Cannot refresh AACP control session: socket is not connected")
                return@launch
            }

            Log.d(TAG, "Refreshing AACP control session after $reason")
            val conversationAwarenessValue = aacpManager.getControlCommandStatus(
                AACPManager.Companion.ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG
            )?.value?.firstOrNull()

            aacpManager.sendPacket(aacpManager.createHandshakePacket())
            aacpManager.sendSetFeatureFlagsPacket()
            aacpManager.sendNotificationRequest()

            if (conversationAwarenessValue == 0x01.toByte() || conversationAwarenessValue == 0x02.toByte()) {
                aacpManager.sendControlCommand(
                    AACPManager.Companion.ControlCommandIdentifiers.CONVERSATION_DETECT_CONFIG.value,
                    conversationAwarenessValue
                )
            }

            delay(350)
            aacpManager.sendNotificationRequest()
            Log.d(TAG, "AACP control session refresh complete")
        }
    }

    @Synchronized
    @SuppressLint("MissingPermission", "UnspecifiedRegisterReceiverFlag")
    fun connectToSocket(
        adapter: BluetoothAdapter, device: BluetoothDevice, manual: Boolean = false,
        requestActive: () -> Boolean = { true }
    ) {
        if (!requestActive()) return
        if (!earbudConnectionPolicy.canConnectControl) {
            Log.i(TAG, "Skipping AACP connection: buds in closed case")
            disconnectAudio(device, EARBUDS_UNAVAILABLE_REASON)
            return
        }
        val currentSocket = aacpSessions.currentKey() ?: BluetoothConnectionManager.aacpSocket
        if (currentSocket?.isConnected == true) {
            if (!aacpConnectionState.value.connected) {
                aacpSessions.install(currentSocket, device.address) { this.device = device }
                connectionNotification.refresh()
            }
            Log.d(TAG, "AACP socket is already connected, skipping duplicate request")
            return
        }
        Log.d(TAG, "<LogCollector:Start> Connecting to socket")
        val uuid: ParcelUuid = ParcelUuid.fromString("74ec2172-0bad-4d01-8f77-997b2be0722a")
//        if (!isConnectedLocally) {
        val socket = try {
            createBluetoothSocket(adapter, device, uuid, 4097)
        } catch (e: Exception) {
            if (!requestActive()) return
            Log.e(TAG, "Failed to create BluetoothSocket: ${e.message}")
            return
        }

        var socketGeneration = 0L
        try {
            connectAacpTransport(socket)
            if (!requestActive() || !earbudConnectionPolicy.canConnectControl) {
                socket.close()
                return
            }
            if (!socket.isConnected) throw IOException("AACP socket is not connected")

            val hasCachedModel = device.address.equals(
                sharedPreferences.getString("airpods_model_address", ""),
                ignoreCase = true
            )
            if (!hasCachedModel) airpodsInstance = null
            socketGeneration = aacpSessions.install(socket, device.address) {
                aacpManager.disconnected()
                smartRoutingPlayback.reset()
                pausedForWear = false
                lastAudioSourceMac = null
                lastAudioSourceType = null
                this@AirPodsService.device = device
                earDetectionNotification.status = listOf(0x01, 0x01)
                BluetoothConnectionManager.aacpSocket = socket
            }
            aacpSessions.readSnapshot(::configureVendorAttSocket)

            if (airpodsInstance == null && hasCachedModel && config.airpodsModelNumber.isNotEmpty()) {
                val model = AirPodsModels.getModelByModelNumber(config.airpodsModelNumber)
                if (model != null) {
                    airpodsInstance = AirPodsInstance(
                        name = config.airpodsName,
                        model = model,
                        actualModelNumber = config.airpodsModelNumber,
                        serialNumber = config.airpodsSerialNumber,
                        leftSerialNumber = config.airpodsLeftSerialNumber,
                        rightSerialNumber = config.airpodsRightSerialNumber,
                        version1 = config.airpodsVersion1,
                        version2 = config.airpodsVersion2,
                        version3 = config.airpodsVersion3,
                    )
                    setMetadatas(device)
                }
            }

            connectionNotification.refresh()
            miLinkBridge?.publishState("AirPods connected")
            publishKeepHeartRateState()
            Log.d(TAG, "<LogCollector:Complete:Success> Socket connected")
            sharedPreferences.edit { putBoolean("connection_successful", true) }
            if (!sharedPreferences.contains("first_connection_successful_time")) {
                sharedPreferences.edit {
                    putLong("first_connection_successful_time", System.currentTimeMillis())
                }
            }
            sendBroadcast(Intent(AirPodsNotifications.AIRPODS_L2CAP_CONNECTED).apply {
                setPackage(packageName)
            })
            if (!requestActive() || !earbudConnectionPolicy.canConnectControl) {
                if (!finishAacpSession(socket, socketGeneration, "connection request cancelled")) {
                    runCatching { socket.close() }
                }
                return
            }
            socket.let {
                aacpManager.sendPacket(aacpManager.createHandshakePacket())
                aacpManager.sendSetFeatureFlagsPacket()
                aacpManager.sendNotificationRequest()
                Log.d(TAG, "Requesting proximity keys")
                aacpManager.sendRequestProximityKeys((AACPManager.Companion.ProximityKeyType.IRK.value + AACPManager.Companion.ProximityKeyType.ENC_KEY.value).toByte())
                CoroutineScope(Dispatchers.IO).launch {
                    delay(200)
                    if (BluetoothConnectionManager.aacpSocket !== socket) return@launch
                    aacpManager.sendPacket(aacpManager.createHandshakePacket())
                    delay(200)
                    if (BluetoothConnectionManager.aacpSocket !== socket) return@launch
                    aacpManager.sendSetFeatureFlagsPacket()
                    delay(200)
                    if (BluetoothConnectionManager.aacpSocket !== socket) return@launch
                    aacpManager.sendNotificationRequest()
                    delay(200)
                    if (BluetoothConnectionManager.aacpSocket !== socket) return@launch
                    aacpManager.sendSomePacketIDontKnowWhatItIs()
                    delay(200)
                    if (BluetoothConnectionManager.aacpSocket !== socket) return@launch
                    aacpManager.sendRequestProximityKeys((AACPManager.Companion.ProximityKeyType.IRK.value + AACPManager.Companion.ProximityKeyType.ENC_KEY.value).toByte())
                    if (!handleIncomingCallOnceConnected) {
                        if (SpatialAudioMode.fromPreferences(sharedPreferences) ==
                            SpatialAudioMode.HEAD_TRACKED
                        ) {
                            // The PLAYING broadcast may have happened while the
                            // service was stopped, so query again once AACP is usable.
                            refreshCurrentA2dpPlaybackState("AACP connected")
                        } else {
                            startHeadTracking()
                        }
                    } else {
                        handleIncomingCall()
                    }
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (BluetoothConnectionManager.aacpSocket !== socket) return@postDelayed
                        aacpManager.sendPacket(aacpManager.createHandshakePacket())
                        aacpManager.sendSetFeatureFlagsPacket()
                        aacpManager.sendNotificationRequest()
                        aacpManager.sendRequestProximityKeys(AACPManager.Companion.ProximityKeyType.IRK.value)
                        if (!handleIncomingCallOnceConnected) stopHeadTracking()
                    }, 5000)

                    sendBroadcast(
                        Intent(AirPodsNotifications.AIRPODS_CONNECTED).putExtra("device", device)
                            .apply {
                                setPackage(packageName)
                            })

                    setupStemActions()
                    stopOrphanedHeartRateSampling("new AACP connection while disabled")
                    startHeartRateProbeIfRequested()

                    while (socket.isConnected) {
                        try {
                            val buffer = ByteArray(1024)
                            val bytesRead = it.inputStream.read(buffer)
                            if (BluetoothConnectionManager.aacpSocket !== socket) return@launch
                            var data: ByteArray
                            if (bytesRead > 0) {
                                data = buffer.copyOfRange(0, bytesRead)
                                sendBroadcast(Intent(AirPodsNotifications.AIRPODS_DATA).apply {
                                    putExtra("data", buffer.copyOfRange(0, bytesRead))
                                    setPackage(packageName)
                                })
                                val bytes = buffer.copyOfRange(0, bytesRead)
                                val formattedHex = bytes.joinToString(" ") { "%02X".format(it) }
//                                    CrossDevice.sendReceivedPacket(bytes)
                                val suppressRawPacketLogging = try {
                                    aacpSessions.withCurrent(socket, socketGeneration) {
                                        aacpManager.receivePacket(data)
                                    } ?: return@launch
                                } catch (e: Exception) {
                                    // A malformed or fragmented protocol packet is not a socket
                                    // disconnect. Keep the AACP session alive and wait for the next
                                    // read instead of tearing down the AirPods control connection.
                                    val isProximityKeysPacket = data.size >= 5 &&
                                        data[4] == AACPManager.Companion.Opcodes.PROXIMITY_KEYS_RSP
                                    val loggedPayload = if (isProximityKeysPacket) {
                                        "<redacted proximity keys packet, size=${data.size}>"
                                    } else {
                                        formattedHex
                                    }
                                    Log.w(
                                        TAG,
                                        "Ignoring malformed AACP packet: $loggedPayload",
                                        e
                                    )
                                    isProximityKeysPacket
                                }

                                if (!suppressRawPacketLogging && !isHeadTrackingData(data)) {
                                    Log.d("AirPodsData", "Data received: $formattedHex")
                                    packetLogRepository.record(data, "AirPods")
                                }

                            } else if (bytesRead == -1) {
                                Log.d("AirPodsService", "socket closed (bytesRead = -1)")
                                traceConnectionEvent("aacp_eof", "transport_closed; HCI reason requires Bluetooth log")
                                finishAacpSession(socket, socketGeneration, "AACP socket closed")
                                return@launch
                            }
                        } catch (e: Exception) {
                            if (!aacpSessions.isCurrent(socket, socketGeneration)) return@launch
                            Log.w(TAG, "Error reading data, we have probably disconnected.")
                            traceConnectionEvent("aacp_read_failed", e.javaClass.simpleName)
                            e.printStackTrace()
                            finishAacpSession(socket, socketGeneration, "AACP socket read failed")
                            return@launch
                        }

                    }
                    if (!aacpSessions.isCurrent(socket, socketGeneration)) return@launch
                    Log.d("AirPods Service", "socket closed")
                    finishAacpSession(socket, socketGeneration, "AACP socket loop ended")
                }
            }
        } catch (error: Exception) {
            if (!finishAacpSession(socket, socketGeneration, "AACP connection failed")) {
                runCatching { socket.close() }
            }
            if (!requestActive()) return
            Log.w(TAG, "<LogCollector:Complete:Failed> AACP connection failed", error)
            if (manual) {
                sendToast("耳机控制连接失败，请重试。")
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun connectAacpTransport(socket: BluetoothSocket) {
        val connecting = AtomicBoolean(true)
        val timeout = audioFeatureScope.launch(Dispatchers.IO, start = CoroutineStart.UNDISPATCHED) {
            try {
                delay(AACP_CONNECT_TIMEOUT_MS)
            } finally {
                // BluetoothSocket.connect() is blocking. Closing the candidate interrupts it.
                if (connecting.compareAndSet(true, false)) runCatching { socket.close() }
            }
        }
        try {
            socket.connect()
            if (!connecting.compareAndSet(true, false)) throw IOException("AACP connection timed out")
        } finally {
            connecting.set(false)
            timeout.cancel()
        }
    }

    fun disconnectForCD() {
        attManager.disconnected()
        resetHeartRateMonitoringForSession(
            reason = "cross-device disconnect",
            sendStop = true
        )
        BluetoothConnectionManager.aacpSocket?.close()
        smartRoutingTakeoverJob?.cancel()
        MediaController.finishTakeoverPause(resumePlayback = false)
        Log.d(TAG, "Disconnected from AirPods")
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        bluetoothAdapter.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile == BluetoothProfile.A2DP) {
                    val connectedDevices = proxy.connectedDevices
                    if (connectedDevices.isNotEmpty()) {
                        MediaController.sendPause()
                    }
                }
                bluetoothAdapter.closeProfileProxy(profile, proxy)
            }

            override fun onServiceDisconnected(profile: Int) {}
        }, BluetoothProfile.A2DP)
//        isConnectedLocally = false
//        CrossDevice.isAvailable = true
    }

    fun disconnectAirPods() {
        val socket = BluetoothConnectionManager.aacpSocket ?: return
        val disconnectTarget = device
        val wasPlaying = isAirPodsA2dpPlaying
        if (!finishAacpSession(socket, aacpConnectionState.value.generation,
                "manual AirPods disconnect", sendStop = true)) return

        disconnectTarget?.let {
            if (wasPlaying) MediaController.sendPause()
            requestAudio(it, AudioRequest.DISCONNECT) { !aacpConnectionState.value.connected }
        }
    }

    val earDetectionNotification = AirPodsNotifications.EarDetection()
    val ancNotification = AirPodsNotifications.ANC()
    val batteryNotification = AirPodsNotifications.BatteryNotification()
    val conversationAwarenessNotification =
        AirPodsNotifications.ConversationalAwarenessNotification()

    @Suppress("unused")
    fun setEarDetection(enabled: Boolean) {
        if (config.earDetectionEnabled != enabled) {
            config.earDetectionEnabled = enabled
            sharedPreferences.edit { putBoolean("automatic_ear_detection", enabled) }
        }
    }

    fun getBattery(): List<Battery> {
//        if (!isConnectedLocally && CrossDevice.isAvailable) {
//            batteryNotification.setBattery(CrossDevice.batteryBytes)
//        }
        return batteryNotification.getBattery()
    }

    /** App UI reads the existing battery snapshot only after a real sample in the active AACP session. */
    fun getBatteryForCurrentSession(): List<Battery> = readCurrentSessionBattery(
        sampleGeneration = aacpBatterySampleGeneration,
        connection = { aacpConnectionState.value },
        readBattery = { batteryNotification.getBattery() },
    )

    @Volatile private var lastAudioDisconnectRequest: String = "none"
    @Volatile private var lastAudioDisconnectRequestAt: Long = 0

    private fun traceConnectionEvent(event: String, reason: String) {
        // Diagnostics must not prevent the existing connection action, including during initialization.
        val state = runCatching { diagnosticStateSnapshot().replace('\n', ' ').take(3_000) }
            .getOrElse { "snapshotError=${it.javaClass.simpleName}" }
        Log.i("AirPodsConnectionTrace", "event=$event elapsedRealtimeMs=${SystemClock.elapsedRealtime()} reason=$reason $state")
    }

    private fun disconnectAudio(target: BluetoothDevice?, reason: String) {
        target ?: return
        if (reason == EARBUDS_UNAVAILABLE_REASON && (earbudConnectionPolicy.canConnectAudio ||
                lastAudioRequest == Triple(target.address, aacpConnectionState.value.generation, AudioRequest.RELEASE))
        ) return
        lastAudioDisconnectRequest = reason
        lastAudioDisconnectRequestAt = SystemClock.elapsedRealtime()
        traceConnectionEvent("disconnect_audio_requested", reason)
        requestAudio(target, AudioRequest.RELEASE) {
            when (reason) {
                EARBUDS_UNAVAILABLE_REASON -> !earbudConnectionPolicy.canConnectAudio
                "not_wearing_preference" -> pausedForWear
                else -> false
            }
        }
    }

    private fun connectAudio(target: BluetoothDevice?, requestActive: () -> Boolean = { true }) {
        target ?: return
        val session = aacpConnectionState.value
        requestAudio(target, AudioRequest.CONNECT) {
            session == aacpConnectionState.value && requestActive() &&
                earbudConnectionPolicy.canConnectAudio && !smartRoutingPlayback.yieldedToPeer &&
                !(pausedForWear && config.earDetectionEnabled && config.disconnectWhenNotWearing)
        }
    }

    private fun requestAudio(target: BluetoothDevice, request: AudioRequest, active: () -> Boolean) {
        if (!active()) return
        val id = audioRequestId.incrementAndGet()
        val key = Triple(target.address, aacpConnectionState.value.generation, request)
        lastAudioRequest = null
        fun current() = id == audioRequestId.get() && active() &&
            (device == null || device == target)
        audioFeatureScope.launch(Dispatchers.IO) {
            audioRequestLock.withLock {
                if (!current()) return@withLock
                if (rootBluetooth.audio(target.address, request)) {
                    if (current()) lastAudioRequest = key
                } else if (current()) {
                    withContext(Dispatchers.Main) {
                        if (current()) fallbackAudio(target, request, ::current)
                    }
                }
            }
        }
    }

    // Ordinary installations can still request individual connections on permissive ROMs.
    @SuppressLint("MissingPermission")
    private fun fallbackAudio(target: BluetoothDevice, request: AudioRequest, current: () -> Boolean) {
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) return
        val adapter = getSystemService(BluetoothManager::class.java).adapter ?: return
        val connect = request == AudioRequest.CONNECT
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                try {
                    if (!current()) return
                    val state = proxy.getConnectionState(target)
                    if (connect && state != BluetoothProfile.STATE_DISCONNECTED ||
                        !connect && state == BluetoothProfile.STATE_DISCONNECTED) return
                    proxy.javaClass.getMethod(if (connect) "connect" else "disconnect", BluetoothDevice::class.java)
                        .invoke(proxy, target)
                } catch (error: Exception) {
                    Log.w(TAG, "Audio request failed for profile=$profile", error)
                } finally {
                    adapter.closeProfileProxy(profile, proxy)
                }
            }
            override fun onServiceDisconnected(profile: Int) = Unit
        }
        adapter.getProfileProxy(this, listener, BluetoothProfile.A2DP)
        if (!connect) adapter.getProfileProxy(this, listener, BluetoothProfile.HEADSET)
        if (request == AudioRequest.DISCONNECT) {
            Toast.makeText(this, "如耳机音频仍连接，请在系统蓝牙设置中断开。", Toast.LENGTH_LONG).show()
        }
    }

    fun setName(name: String) {
        aacpManager.sendRename(name)

        if (config.deviceName != name) {
            config.deviceName = name
            device?.let { target ->
                audioFeatureScope.launch(Dispatchers.IO) {
                    val updated = runCatching { target.setAlias(name) == 0 }.getOrDefault(false)
                    if (!updated && device == target && config.deviceName == name) {
                        rootBluetooth.rename(target.address, name)
                    }
                }
            }
            sharedPreferences.edit { putString("name", name) }
        }

        Log.d(TAG, "setName: $name")
    }

    private fun hasHeartRateControl(): Boolean =
        aacpManager.owns || aacpManager.hasLocalHeartRateRoute(localMac)

    private fun canAutoStartHeartRateForKeep(): Boolean {
        if (BluetoothConnectionManager.aacpSocket?.isConnected != true) return false
        if (!earbudConnectionPolicy.canConnectControl) return false
        val capabilities = airpodsInstance?.model?.capabilities ?: return false
        return Capability.HRM in capabilities
    }

    private fun handleKeepHeartRateLease(action: String?, reason: String) {
        val now = SystemClock.elapsedRealtime()
        when (action) {
            KeepHeartRateBridge.LEASE_ACTION_ACQUIRE -> {
                if (!canAutoStartHeartRateForKeep()) {
                    Log.i("HeartRateProbe", "ignored Keep auto-wakeup reason=$reason: AirPods HRM unavailable")
                    publishKeepHeartRateState()
                    return
                }
                val alreadyRequested = synchronized(heartRateProbeLock) {
                    val wasRequested = heartRateProbeRequested
                    keepHeartRateLeaseController.onKeepAcquire(now, KeepHeartRateBridge.LEASE_TTL_MILLIS)
                    if (!wasRequested) {
                        heartRateProbeRequested = true
                        _heartRateProbeEnabled.value = true
                        _heartRateSample.value = null
                    }
                    wasRequested
                }
                scheduleKeepHeartRateLeaseExpiration()
                if (!alreadyRequested) {
                    heartRateRemoteTakeoverGate.onHeartRateRequested()
                    if (hasHeartRateControl()) {
                        startHeartRateProbeIfRequested()
                    } else {
                        requestHeartRateOwnership("keep virtual BLE HRM:$reason")
                    }
                    logHeartRateProbeStatus("keep-wakeup:$reason")
                } else {
                    if (hasHeartRateControl()) {
                        startHeartRateProbeIfRequested()
                    }
                    publishKeepHeartRateState()
                }
            }

            KeepHeartRateBridge.LEASE_ACTION_RENEW -> {
                val renewed = synchronized(heartRateProbeLock) {
                    keepHeartRateLeaseController.onKeepRenew(now, KeepHeartRateBridge.LEASE_TTL_MILLIS)
                }
                if (renewed) {
                    scheduleKeepHeartRateLeaseExpiration()
                }
            }

            KeepHeartRateBridge.LEASE_ACTION_RELEASE -> {
                val shouldStop = synchronized(heartRateProbeLock) {
                    keepHeartRateLeaseController.onKeepRelease()
                }
                keepHeartRateLeaseTimeoutJob?.cancel()
                keepHeartRateLeaseTimeoutJob = null
                if (shouldStop) {
                    stopHeartRateProbe(clearRequest = true, sendStop = true)
                    logHeartRateProbeStatus("keep-release:$reason")
                }
            }
        }
    }

    private fun scheduleKeepHeartRateLeaseExpiration() {
        keepHeartRateLeaseTimeoutJob?.cancel()
        keepHeartRateLeaseTimeoutJob = heartRateProbeScope.launch {
            delay(KeepHeartRateBridge.LEASE_TTL_MILLIS + 500L)
            val shouldStop = synchronized(heartRateProbeLock) {
                keepHeartRateLeaseController.onLeaseTimeoutCheck(SystemClock.elapsedRealtime())
            }
            if (shouldStop) {
                stopHeartRateProbe(clearRequest = true, sendStop = true)
                logHeartRateProbeStatus("keep-lease-expired")
            }
        }
    }

    fun setHeartRateMonitoringEnabled(enabled: Boolean) {
        if (enabled) {
            heartRateRemoteTakeoverGate.onHeartRateRequested()
            synchronized(heartRateProbeLock) {
                keepHeartRateLeaseController.onManualToggle(true)
                heartRateProbeRequested = true
                _heartRateProbeEnabled.value = true
                _heartRateSample.value = null
            }
            if (hasHeartRateControl()) {
                startHeartRateProbeIfRequested()
            } else {
                requestHeartRateOwnership("heart-rate switch enabled")
            }
        } else {
            synchronized(heartRateProbeLock) {
                keepHeartRateLeaseController.onManualToggle(false)
            }
            keepHeartRateLeaseTimeoutJob?.cancel()
            keepHeartRateLeaseTimeoutJob = null
            stopHeartRateProbe(clearRequest = true, sendStop = true)
        }
        logHeartRateProbeStatus(if (enabled) "enabled" else "disabled")
    }

    private fun resetHeartRateMonitoringForSession(reason: String, sendStop: Boolean) {
        aacpManager.clearHeartRateAudioRoute()
        val wasActive = stopHeartRateProbe(clearRequest = true, sendStop = sendStop)
        if (wasActive) logHeartRateProbeStatus("session-reset:$reason")
    }

    private fun scheduleHeartRateProbeAfterOwnershipSettled(reason: String) {
        heartRateOwnershipSettleJob?.cancel()
        heartRateOwnershipSettleJob = heartRateProbeScope.launch {
            delay(HEART_RATE_OWNERSHIP_SETTLE_MILLIS)
            if (!heartRateProbeRequested || !hasHeartRateControl()) return@launch
            Log.i("HeartRateProbe", "ownership settled; starting session reason=$reason")
            startHeartRateProbeIfRequested()
        }
    }

    private fun handleRemoteStreamingStateChanged(
        sender: String,
        isStreaming: Boolean,
        reason: String
    ) {
        if (sender.equals(localMac, ignoreCase = true)) return
        val senderKey = sender.uppercase()
        if (isStreaming) {
            remoteStreamingDevices.add(senderKey)
        } else {
            remoteStreamingDevices.remove(senderKey)
        }
        // A new control session may report the audio source that was active before this request.
        if (isStreaming && smartRoutingTakeoverJob?.isActive == true) return
        if (!heartRateRemoteTakeoverGate.onRemoteStreamingStateChanged(isStreaming)) {
            if (isStreaming && heartRateProbeRequested) {
                Log.d(
                    TAG,
                    "Ignoring pre-existing remote playback while heart-rate takeover settles " +
                        "sender=$sender reason=$reason"
                )
            }
            return
        }

        releaseAudioToPeer(reason)
    }

    private fun beginRemoteAudioHandoff(): Boolean {
        val beganHandoff = smartRoutingPlayback.yieldToPeer()
        smartRoutingTakeoverJob?.cancel()
        if (beganHandoff) {
            // Yield playback ownership only. Disabling A2DP or HFP here makes Android
            // select the speaker until the phone has reconnected both profiles.
            val routed = device?.let { isAirPodsMediaRoute(it.address) } == true
            MediaController.pauseForOtherDevice(routed)
            Log.i(TAG, "Yielding playback without changing Bluetooth profiles, AirPods route=$routed")
            reportSmartRoutingPlayback()
        }
        return beganHandoff
    }

    private fun releaseAudioToPeer(reason: String, explicitRequest: Boolean = false) {
        val session = aacpConnectionState.value
        val beganHandoff = beginRemoteAudioHandoff()
        if (!beganHandoff && !explicitRequest) return
        Log.d(TAG, "Releasing local AACP ownership: $reason")
        val releaseHeartRateControl = heartRateProbeRequested && hasHeartRateControl()
        releaseOwnershipAfterHeartRateStops(reason) {
            aacpSessions.readSnapshot { current ->
                if (current != session || !smartRoutingPlayback.yieldedToPeer) return@readSnapshot
                if (explicitRequest || aacpManager.owns || releaseHeartRateControl) {
                    aacpManager.sendControlCommand(
                        AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value,
                        byteArrayOf(0x00)
                    )
                }
            }
        }
    }

    private fun releaseOwnershipAfterHeartRateStops(reason: String, release: () -> Unit) {
        if (heartRateRemoteReleaseJob?.isActive == true) {
            Log.d("HeartRateProbe", "remote ownership release already pending reason=$reason")
            return
        }
        aacpManager.clearHeartRateAudioRoute()
        heartRateRemoteReleaseJob = heartRateProbeScope.launch {
            try {
                stopHeartRateForRemoteTakeover(reason)
                release()
            } finally {
                heartRateRemoteReleaseJob = null
            }
        }
    }

    private suspend fun stopHeartRateForRemoteTakeover(reason: String) {
        val wasActive = stopHeartRateProbe(clearRequest = true, sendStop = false)
        if (!wasActive) return
        logHeartRateProbeStatus("session-reset:$reason")

        if (BluetoothConnectionManager.aacpSocket?.isConnected != true) return
        val acknowledgement = CompletableDeferred<Unit>()
        synchronized(heartRateProbeLock) {
            pendingHeartRateStopAcknowledgement?.cancel()
            pendingHeartRateStopAcknowledgement = acknowledgement
        }
        val stopSent = aacpManager.sendHeartRateSampling(0)
        if (!stopSent) {
            synchronized(heartRateProbeLock) {
                if (pendingHeartRateStopAcknowledgement === acknowledgement) {
                    pendingHeartRateStopAcknowledgement = null
                }
            }
            Log.w("HeartRateProbe", "could not send sampling stop before $reason")
            return
        }

        val acknowledged = withTimeoutOrNull(HEART_RATE_STOP_ACK_TIMEOUT_MILLIS) {
            acknowledgement.await()
            true
        } ?: false
        synchronized(heartRateProbeLock) {
            if (pendingHeartRateStopAcknowledgement === acknowledgement) {
                pendingHeartRateStopAcknowledgement = null
            }
        }
        if (!acknowledged) {
            Log.w(
                "HeartRateProbe",
                "sampling stop acknowledgement timed out; releasing ownership reason=$reason"
            )
        }
    }

    private fun requestHeartRateOwnership(reason: String) {
        if (!heartRateProbeRequested ||
            BluetoothConnectionManager.aacpSocket?.isConnected != true
        ) return
        if (hasHeartRateControl()) {
            startHeartRateProbeIfRequested()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastHeartRateOwnershipRequestAt <
            HEART_RATE_OWNERSHIP_REQUEST_DEBOUNCE_MILLIS
        ) return
        lastHeartRateOwnershipRequestAt = now

        Log.i("HeartRateProbe", "requesting local AACP ownership reason=$reason")
        aacpManager.sendControlCommand(
            AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION.value,
            1
        )
        reportSmartRoutingPlayback()
        aacpManager.sendSmartRoutingShowUI(localMac)
        aacpManager.sendHijackRequest(localMac)
        smartRoutingPlayback.onLocalTakeoverRequested()
        connectAudio(device)

        heartRateOwnershipTimeoutJob?.cancel()
        heartRateOwnershipTimeoutJob = heartRateProbeScope.launch {
            delay(HEART_RATE_OWNERSHIP_TIMEOUT_MILLIS)
            if (heartRateProbeRequested && !hasHeartRateControl()) {
                Log.w("HeartRateProbe", "local ownership request timed out")
                resetHeartRateMonitoringForSession(
                    reason = "ownership request timed out",
                    sendStop = false
                )
            }
        }
    }

    private fun stopOrphanedHeartRateSampling(reason: String) {
        if (heartRateProbeRequested ||
            BluetoothConnectionManager.aacpSocket?.isConnected != true
        ) return
        aacpManager.sendHeartRateSampling(0)
        Log.i("HeartRateProbe", "orphaned sampling stop sent reason=$reason")
    }

    private fun startHeartRateProbeIfRequested() {
        if (!heartRateProbeRequested) return
        if (BluetoothConnectionManager.aacpSocket?.isConnected != true) {
            Log.i("HeartRateProbe", "waiting for AACP connection")
            return
        }
        if (!hasHeartRateControl()) {
            Log.i("HeartRateProbe", "waiting for local AACP ownership")
            return
        }
        synchronized(heartRateProbeLock) {
            if (heartRateProbeJob?.isActive == true) return
            Log.i("HeartRateProbe", "starting session ownershipConfirmed=${aacpManager.owns} " +
                "localAudioRouteConfirmed=${aacpManager.hasLocalHeartRateRoute(localMac)}")
            _heartRateProbeStreaming.value = false
            lastHeartRateSampleElapsedRealtime = 0L
            val generation = ++heartRateProbeGeneration
            val job = heartRateProbeScope.launch(start = CoroutineStart.LAZY) {
                runHeartRateProbe(generation)
            }
            heartRateProbeJob = job
            job.start()
        }
    }

    private suspend fun runHeartRateProbe(generation: Long) {
        var refreshAttempt = 0
        try {
            while (heartRateProbeRequested &&
                BluetoothConnectionManager.aacpSocket?.isConnected == true &&
                hasHeartRateControl()
            ) {
                var firstSampleTimedOut = false
                synchronized(heartRateProbeLock) {
                    heartRateWarmupRemaining = HEART_RATE_WARMUP_SAMPLES
                    _heartRateProbeStreaming.value = false
                    lastHeartRateSampleElapsedRealtime = 0L
                }
                val attemptStartedAt = SystemClock.elapsedRealtime()
                val started = initializeHeartRateSession()
                if (!started) {
                    Log.w("HeartRateProbe", "session initialization failed")
                } else {
                    Log.i("HeartRateProbe", "sampling request sent interval=1s")
                    while (heartRateProbeRequested &&
                        BluetoothConnectionManager.aacpSocket?.isConnected == true &&
                        hasHeartRateControl()
                    ) {
                        delay(1_000L)
                        val now = SystemClock.elapsedRealtime()
                        val lastSample = lastHeartRateSampleElapsedRealtime
                        val timedOut = when {
                            lastSample == 0L ->
                                now - attemptStartedAt >= HEART_RATE_FIRST_SAMPLE_TIMEOUT_MILLIS
                            else -> now - lastSample >= HEART_RATE_STALL_TIMEOUT_MILLIS
                        }
                        if (timedOut) {
                            firstSampleTimedOut = lastSample == 0L
                            val reason = if (lastSample == 0L) {
                                "first-sample-timeout"
                            } else {
                                "stream-stalled"
                            }
                            Log.w("HeartRateProbe", "refresh requested reason=$reason")
                            break
                        }
                    }
                }

                if (!heartRateProbeRequested ||
                    BluetoothConnectionManager.aacpSocket?.isConnected != true ||
                    !hasHeartRateControl()
                ) break
                aacpManager.sendHeartRateSampling(0)
                if (firstSampleTimedOut) {
                    val fallback = aacpManager.advanceHeartRateServiceFallback()
                    Log.i(
                        "HeartRateProbe",
                        "next sampling attempt service=${fallback.serviceId} source=${fallback.source}"
                    )
                }
                if (refreshAttempt >= HEART_RATE_RETRY_BACKOFF_MILLIS.size) {
                    Log.e("HeartRateProbe", "refresh attempts exhausted")
                    break
                }
                val backoff = HEART_RATE_RETRY_BACKOFF_MILLIS[refreshAttempt++]
                delay(backoff)
            }
        } finally {
            synchronized(heartRateProbeLock) {
                if (generation == heartRateProbeGeneration) {
                    _heartRateProbeStreaming.value = false
                    heartRateProbeJob = null
                }
            }
            logHeartRateProbeStatus("session-ended")
        }
    }

    private suspend fun initializeHeartRateSession(): Boolean {
        // The successful iOS 27 path writes four HID feature reports. HRM and DEVMOTION6 remain
        // active together, so head tracking and the current HRM session stay untouched.
        var resolution = aacpManager.prepareHeartRateSamplingSession()
        if (resolution.serviceId == null) {
            Log.w("HeartRateProbe", "no compatible RTBuddy heart-rate service available")
            return false
        }
        if (resolution.serviceId == 19) {
            if (!initializeLegacyHeartRateAacpSession()) return false
            for (metadataPoll in 0 until 30) {
                resolution = aacpManager.refreshPreparedHeartRateServiceResolution()
                if (resolution.source == HeartRateServiceResolution.Source.METADATA) {
                    break
                }
                delay(50L)
            }
            if (!sendHeartRateFrame {
                    aacpManager.sendControlCommand(
                        AACPManager.Companion.ControlCommandIdentifiers.HRM_STATE.value,
                        true
                    )
                }
            ) return false
            delay(120L)
        }
        Log.i(
            "HeartRateProbe",
            "initializing sampling service=${resolution.serviceId} source=${resolution.source}"
        )
        val packets = aacpManager.createHeartRateStartPackets()
        if (packets.isEmpty()) return false
        val delays = longArrayOf(165L, 45L, 105L)
        packets.forEachIndexed { index, packet ->
            if (!sendHeartRateFrame { aacpManager.sendPacket(packet) }) return false
            if (index < delays.size) delay(delays[index])
        }
        return true
    }

    private suspend fun initializeLegacyHeartRateAacpSession(): Boolean {
        val frames = listOf(
            aacpManager::sendHeartRateConnectService0 to 180L,
            aacpManager::sendHeartRateCapabilitiesService0 to 220L,
            aacpManager::sendHeartRateConnectService4 to 180L,
            aacpManager::sendHeartRateCapabilitiesService4 to 220L
        )
        for ((send, delayAfter) in frames) {
            if (!sendHeartRateFrame(send)) return false
            delay(delayAfter)
        }
        Log.i("HeartRateProbe", "legacy AACP 1.3 heart-rate discovery initialized")
        return true
    }

    private fun sendHeartRateFrame(send: () -> Boolean): Boolean =
        heartRateProbeRequested &&
            BluetoothConnectionManager.aacpSocket?.isConnected == true &&
            hasHeartRateControl() &&
            send()

    private fun stopHeartRateProbe(clearRequest: Boolean, sendStop: Boolean): Boolean {
        val (hadActiveSession, jobToCancel) = synchronized(heartRateProbeLock) {
            val wasActive = heartRateProbeRequested ||
                _heartRateProbeStreaming.value ||
                heartRateProbeJob?.isActive == true ||
                _heartRateSample.value != null
            if (clearRequest) {
                heartRateProbeRequested = false
                _heartRateProbeEnabled.value = false
                keepHeartRateLeaseController.onSessionReset()
            }
            _heartRateSample.value = null
            heartRateProbeGeneration++
            val currentJob = heartRateProbeJob
            heartRateProbeJob = null
            _heartRateProbeStreaming.value = false
            lastHeartRateSampleElapsedRealtime = 0L
            heartRateWarmupRemaining = 0
            wasActive to currentJob
        }
        jobToCancel?.cancel()
        if (clearRequest) {
            heartRateRemoteTakeoverGate.onHeartRateStopped()
            heartRateOwnershipSettleJob?.cancel()
            heartRateOwnershipSettleJob = null
            keepHeartRateLeaseTimeoutJob?.cancel()
            keepHeartRateLeaseTimeoutJob = null
        }
        heartRateOwnershipTimeoutJob?.cancel()
        heartRateOwnershipTimeoutJob = null
        if (hadActiveSession && sendStop &&
            BluetoothConnectionManager.aacpSocket?.isConnected == true
        ) {
            aacpManager.sendHeartRateSampling(0)
        }
        if (hadActiveSession) updateSpatialAudioTracking("heart-rate probe stopped")
        return hadActiveSession
    }

    private fun publishKeepHeartRateState() {
        val budBattery = batteryNotification.getBattery()
            .filter {
                (it.component == BatteryComponent.LEFT || it.component == BatteryComponent.RIGHT) &&
                    it.level in 0..100
            }
            .minOfOrNull { it.level } ?: -1
        val bridgeName = config.deviceName.takeIf { it.isNotBlank() && it != "AirPods" }
            ?: airpodsInstance?.model?.displayName
            ?: config.deviceName
        KeepHeartRateBridge.publish(
            context = this,
            enabled = _heartRateProbeEnabled.value,
            streaming = _heartRateProbeStreaming.value,
            sample = _heartRateSample.value,
            deviceName = bridgeName,
            batteryLevel = budBattery,
            bridgeToken = keepHeartRateBridgeToken,
            hrmAvailable = canAutoStartHeartRateForKeep()
        )
    }

    private fun logHeartRateProbeStatus(reason: String) {
        val sample = _heartRateSample.value
        publishKeepHeartRateState()
        Log.i(
            "HeartRateProbe",
            "status reason=$reason requested=$heartRateProbeRequested " +
                "streaming=${_heartRateProbeStreaming.value} ownershipConfirmed=${aacpManager.owns} " +
                "localAudioRouteConfirmed=${aacpManager.hasLocalHeartRateRoute(localMac)} connected=" +
                "${BluetoothConnectionManager.aacpSocket?.isConnected == true} " +
                "bpm=${sample?.bpm ?: "none"} sequence=${sample?.sequence ?: "none"}"
        )
    }

    fun recentPacketSnapshot(): String {
        if (!::packetLogRepository.isInitialized) return "recentAacpPackets=uninitialized"
        val entries = packetLogRepository.snapshot()
        if (entries.isEmpty()) return "recentAacpPackets=none"
        return buildString {
            appendLine("recentAacpPacketCount=${entries.size}")
            entries.forEach { appendLine(it) }
        }.trimEnd()
    }

    /** Read cached state only; collecting diagnostics must never take over the audio route. */
    fun diagnosticStateSnapshot(): String = buildString {
        appendLine("airPodsService=running")
        appendLine("localBluetoothAddress=$localMac, airPodsAddress=${device?.address}")
        val modelDisplay = airpodsInstance?.model?.displayName ?: "unknown"
        val modelNumber = airpodsInstance?.actualModelNumber?.takeIf { it.isNotBlank() }
            ?: if (::config.isInitialized) config.airpodsModelNumber.ifBlank { "unknown" } else "unknown"
        appendLine("airPodsModel=$modelDisplay ($modelNumber)")
        if (::config.isInitialized) {
            appendLine(
                "airPodsFirmware=v1:${config.airpodsVersion1.ifBlank { "-" }}," +
                    "v2:${config.airpodsVersion2.ifBlank { "-" }}," +
                    "v3:${config.airpodsVersion3.ifBlank { "-" }}," +
                    "hw:${config.airpodsHardwareRevision.ifBlank { "-" }}"
            )
        }
        val batteries = batteryNotification.getBattery()
        appendLine(
            "batteryReported=" + if (batteries.isEmpty()) "none" else batteries.joinToString(";") {
                "c${it.component}:${it.level}%/s${it.status}"
            }
        )
        appendLine(
            "earDetectionReported=" + earDetectionNotification.status.joinToString(",") {
                "0x%02X".format(it)
            }
        )
        if (::bleManager.isInitialized) {
            val bleStatus = bleManager.getMostRecentStatus()
            if (bleStatus != null) {
                val ageMs = (System.currentTimeMillis() - bleStatus.lastSeen).coerceAtLeast(0L)
                appendLine(
                    "bleRecentStatus=model:${bleStatus.model},lidOpen:${bleStatus.lidOpen}," +
                        "leftInEar:${bleStatus.isLeftInEar},rightInEar:${bleStatus.isRightInEar}," +
                        "conn:${bleStatus.connectionState},ageMs:$ageMs"
                )
            } else {
                appendLine("bleRecentStatus=none")
            }
        }
        appendLine("lastAudioDisconnectRequest=$lastAudioDisconnectRequest")
        appendLine("lastAudioDisconnectRequestAgeMs=" + if (lastAudioDisconnectRequestAt > 0) {
            (SystemClock.elapsedRealtime() - lastAudioDisconnectRequestAt).toString()
        } else "none")
        appendLine("aacpConnected=${BluetoothConnectionManager.aacpSocket?.isConnected == true}")
        appendLine("attSettingsRequested=$vendorAttSettingsRequested")
        appendLine("attConnected=${::attManager.isInitialized && attManager.isConnected}")
        appendLine("inCallCached=$isInCall")
        appendLine("a2dpPlayingReported=$isAirPodsA2dpPlaying")
        appendLine("headTrackingActive=$isHeadTrackingActive")
        appendLine("ancModeReported=${ancNotification.status}")
        appendLine("remoteStreamingDeviceCount=${remoteStreamingDevices.size}")
        appendLine("remoteStreamingDevices=${remoteStreamingDevices.take(16).joinToString(",")}")
        if (::aacpManager.isInitialized) {
            val source = aacpManager.audioSource
            appendLine("audioSourceAddress=${source?.mac ?: "unknown"}")
            appendLine("connectedDevicesReported=" + aacpManager.connectedDevices.take(16).joinToString(";") {
                "${it.mac}:${it.type}"
            })
            appendLine("ownsConnectionCached=${aacpManager.owns}")
            appendLine("ownsConnectionReported=" +
                (aacpManager.getControlCommandStatus(AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION)
                    ?.value?.firstOrNull()?.toInt()?.toString() ?: "unknown"))
            appendLine("audioSourceType=${source?.type?.name ?: "unknown"}")
            appendLine("audioSourceRelation=" + when {
                source == null -> "unknown"
                source.type == AACPManager.Companion.AudioSourceType.NONE -> "none"
                localMac.isBlank() -> "unknown"
                source.mac.equals(localMac, ignoreCase = true) -> "local"
                else -> "remote"
            })
        } else appendLine("aacpState=uninitialized")
        if (::sharedPreferences.isInitialized) {
            appendLine("spatialAudioModeRequested=${SpatialAudioMode.fromPreferences(sharedPreferences)}")
            appendLine("spatialAudioFeatureEnabled=${SpatialAudioPreferences(sharedPreferences).enabled}")
        }
        appendLine("miLinkSpatialCapabilityChecked=${miLinkBridge?.spatialAudioCapabilityChecked ?: false}")
        appendLine("miLinkSpatialAvailable=${miLinkBridge?.spatialAudioAvailable ?: false}")
        appendLine("heartRateEnabled=${_heartRateProbeEnabled.value}")
        appendLine("heartRateStreaming=${_heartRateProbeStreaming.value}")
        val lastSampleAt = lastHeartRateSampleElapsedRealtime
        appendLine("heartRateLastSampleAgeMs=" + if (lastSampleAt > 0) {
            (SystemClock.elapsedRealtime() - lastSampleAt).toString()
        } else "none")
    }

    fun canPlayNotificationAnnouncement(
        routedOutputAddresses: List<String>
    ): Boolean = aacpSessions.readSnapshot { connection ->
        if (!::aacpManager.isInitialized || localMac.isBlank()) return@readSnapshot false
        val source = aacpManager.audioSource
        val sourceIsLocal = source != null &&
            source.type != AACPManager.Companion.AudioSourceType.NONE &&
            source.mac.equals(localMac, ignoreCase = true)
        val sourceIsRemote = source != null &&
            source.type != AACPManager.Companion.AudioSourceType.NONE &&
            !source.mac.equals(localMac, ignoreCase = true)
        // Idle AirPods report NONE with either this phone's address or an unassigned address.
        // Require Android to route speech to this headset and a live control session.
        val socket = aacpSessions.currentKey()
        val confirmedIdleLocalRoute = NotificationAnnouncementRoutePolicy.confirmsIdleLocalRoute(
            controlSessionConnected = connection.connected && socket != null &&
                socket === BluetoothConnectionManager.aacpSocket && socket.isConnected,
            audioSourceIsIdle = source?.type == AACPManager.Companion.AudioSourceType.NONE,
            audioSourceAddress = source?.mac,
            localAddress = localMac,
            headsetAddress = connection.deviceAddress,
            routedOutputAddresses = routedOutputAddresses
        )
        val allowed = NotificationAnnouncementRoutePolicy.canAnnounce(
            localOwnsConnection = aacpManager.owns,
            remoteDeviceStreaming = remoteStreamingDevices.isNotEmpty(),
            activeAudioSourceIsLocal = sourceIsLocal,
            activeAudioSourceIsRemote = sourceIsRemote,
            confirmedIdleLocalRoute = confirmedIdleLocalRoute
        )
        if (allowed && !aacpManager.owns && sourceIsLocal) {
            Log.i(
                TAG,
                "Notification announcement allowed by confirmed local audio source fallback"
            )
        }
        if (allowed && !aacpManager.owns && confirmedIdleLocalRoute) {
            Log.i(TAG, "Notification announcement allowed by confirmed idle local audio route")
        }
        if (!allowed) {
            Log.d(
                TAG,
                "Notification announcement blocked: owns=${aacpManager.owns}, " +
                    "remoteStreaming=${remoteStreamingDevices.isNotEmpty()}, " +
                    "sourceIsLocal=$sourceIsLocal, sourceIsRemote=$sourceIsRemote, " +
                    "confirmedIdleLocalRoute=$confirmedIdleLocalRoute, " +
                    "audioSourceMac=${source?.mac}, audioSourceType=${source?.type?.name}"
            )
        }
        allowed
    }

    @SuppressLint("MissingPermission")
    override fun onDestroy() {
        io.github.n0rthisle.applepods.utils.ProcessLifecycleTrace.record("airpods_service_destroy", "blocked=$blockedAtCreation")
        if (blockedAtCreation) {
            heartRateProbeScope.cancel()
            audioFeatureScope.cancel()
            super.onDestroy()
            return
        }
        connectionNotification.close()
        miLinkBridge?.close()
        appleDeviceEmulationObservationJob?.cancel()
        attManager.close()
        remoteStreamingDevices.clear()
        packetLogRepository.close()
        Log.d(TAG, "Service stopped is being destroyed for some reason!")

        sharedPreferences.unregisterOnSharedPreferenceChangeListener(this)

        try {
            unregisterReceiver(bluetoothReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            unregisterReceiver(externalBroadcastReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            unregisterReceiver(connectionReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            unregisterReceiver(earReceiver)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        try {
            bleManager.stopScanning()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        if (checkSelfPermission("android.permission.READ_PHONE_STATE") == PackageManager.PERMISSION_GRANTED) {
            telephonyManager.unregisterTelephonyCallback(phoneStateListener)
        }
        resetHeartRateMonitoringForSession(
            reason = "service destroyed",
            sendStop = true
        )
        heartRateProbeScope.cancel()
        audioFeatureScope.cancel()
        spatialHeadTrackerBridge.stop()
        rootAvrcpVolumeController.cancel()
//        isConnectedLocally = false
//        CrossDevice.isAvailable = true
        super.onDestroy()
    }

    private fun isHiddenFromRecentsTaskRemoval(rootIntent: Intent?): Boolean {
        val excludedByFlag =
            ((rootIntent?.flags ?: 0) and Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS) != 0
        val excludedByPref =
            ::sharedPreferences.isInitialized &&
                sharedPreferences.getBoolean(PREFERENCE_HIDE_FROM_RECENTS, false)
        return excludedByFlag || excludedByPref
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val hiddenFromRecents = isHiddenFromRecentsTaskRemoval(rootIntent)
        val now = SystemClock.elapsedRealtime()
        val keepLeaseActive = synchronized(heartRateProbeLock) {
            keepHeartRateLeaseController.isKeepLeaseActive(now)
        }
        io.github.n0rthisle.applepods.utils.ProcessLifecycleTrace.record(
            "task_removed",
            "blocked=$blockedAtCreation stickyService=true " +
                "hiddenFromRecents=$hiddenFromRecents keepLeaseActive=$keepLeaseActive"
        )
        if (blockedAtCreation) {
            super.onTaskRemoved(rootIntent)
            return
        }
        val preserveHeartRate = synchronized(heartRateProbeLock) {
            keepHeartRateLeaseController.shouldPreserveOnTaskRemoved(hiddenFromRecents, now)
        }
        if (preserveHeartRate) {
            Log.i(
                "HeartRateProbe",
                "preserving heart-rate monitoring across task removal " +
                    "(hiddenFromRecents=$hiddenFromRecents keepLeaseActive=$keepLeaseActive)"
            )
            super.onTaskRemoved(rootIntent)
            return
        }
        resetHeartRateMonitoringForSession(
            reason = "app task removed",
            sendStop = true
        )
        super.onTaskRemoved(rootIntent)
    }

    var isHeadTrackingActive = false

    @SuppressLint("MissingPermission")
    private fun refreshCurrentA2dpPlaybackState(reason: String) {
        Log.d(TAG, "Querying current AirPods A2DP playback state: $reason")
        val savedMac = macAddress.takeIf { it.isNotBlank() }
            ?: sharedPreferences.getString("mac_address", null)
        if (savedMac.isNullOrBlank()) {
            isAirPodsA2dpPlaying = false
            updateSpatialAudioTracking("$reason; no saved AirPods")
            return
        }

        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        val target = try {
            bluetoothAdapter.getRemoteDevice(savedMac)
        } catch (error: IllegalArgumentException) {
            Log.w(TAG, "Cannot query A2DP playback for invalid address $savedMac", error)
            isAirPodsA2dpPlaying = false
            updateSpatialAudioTracking("$reason; invalid AirPods address")
            return
        }
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                if (profile != BluetoothProfile.A2DP) return
                val a2dp = proxy as BluetoothA2dp
                val reflectedPlaying = try {
                    val method = BluetoothA2dp::class.java.getDeclaredMethod(
                        "isA2dpPlaying",
                        BluetoothDevice::class.java
                    )
                    method.isAccessible = true
                    method.invoke(a2dp, target) as? Boolean
                } catch (error: Exception) {
                    Log.w(TAG, "BluetoothA2dp.isA2dpPlaying unavailable", error)
                    null
                }
                val targetConnected = a2dp.getConnectionState(target) ==
                    BluetoothProfile.STATE_CONNECTED
                val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
                val playing = reflectedPlaying
                    ?: (targetConnected && audioManager.isMusicActive)
                bluetoothAdapter.closeProfileProxy(profile, proxy)

                Handler(Looper.getMainLooper()).post {
                    isAirPodsA2dpPlaying = playing
                    reportSmartRoutingPlayback()
                    Log.i(
                        TAG,
                        "Current AirPods A2DP playing=$playing " +
                            "(connected=$targetConnected): $reason"
                    )
                    updateSpatialAudioTracking(reason)
                }
            }

            override fun onServiceDisconnected(profile: Int) = Unit
        }

        if (!bluetoothAdapter.getProfileProxy(this, listener, BluetoothProfile.A2DP)) {
            Log.w(TAG, "Could not obtain A2DP profile proxy: $reason")
            isAirPodsA2dpPlaying = false
            updateSpatialAudioTracking("$reason; A2DP proxy unavailable")
        }
    }

    private fun effectiveSpatialAudioMode(): SpatialAudioMode {
        val preferences = SpatialAudioPreferences(sharedPreferences)
        val capability = preferences.capability
        if (!preferences.enabled || !capability.checked || !capability.spatializerAvailable ||
            capability.error != null
        ) return SpatialAudioMode.OFF
        val selectedMode = SpatialAudioMode.fromPreferences(sharedPreferences)
        return if (selectedMode == SpatialAudioMode.HEAD_TRACKED && !capability.helperAvailable) {
            SpatialAudioMode.FIXED
        } else {
            selectedMode
        }
    }

    private fun shouldRunSpatialAudio(): Boolean {
        return effectiveSpatialAudioMode() ==
            SpatialAudioMode.HEAD_TRACKED &&
            isAirPodsA2dpPlaying &&
            BluetoothConnectionManager.aacpSocket?.isConnected == true
    }

    private fun scheduleAirPodsAbsoluteVolumeResync(reason: String, delayMs: Long) {
        if (earlyA2dpVolumeResyncInFlight) return
        val generation = a2dpVolumeResyncGeneration.incrementAndGet()
        Handler(Looper.getMainLooper()).postDelayed({
            if (generation != a2dpVolumeResyncGeneration.get()) {
                Log.d(TAG, "Skipping superseded A2DP volume resync: $reason")
                return@postDelayed
            }
            if (earlyA2dpVolumeResyncInFlight ||
                SystemClock.elapsedRealtime() - lastA2dpVolumeResyncAt < A2DP_VOLUME_RESYNC_DEBOUNCE_MS
            ) return@postDelayed
            resendAirPodsAbsoluteVolume(reason, generation)
        }, delayMs)
    }

    private fun cancelPendingAirPodsAbsoluteVolumeResync(reason: String) {
        a2dpVolumeResyncGeneration.incrementAndGet()
        Log.d(TAG, "Cancelled pending A2DP volume resync: $reason")
    }

    @SuppressLint("MissingPermission", "SoonBlockedPrivateApi")
    private fun resendAirPodsAbsoluteVolume(reason: String, generation: Long) {
        if (!isAirPodsA2dpPlaying) {
            // The player can remain music-active across a handoff, with no new start edge.
            // Let the prewarmed bridge verify target playback before Android's delayed broadcast.
            if (smartRoutingPlayback.canAwaitLocalVolume(
                    musicActive = MediaController.getMusicActive(),
                    announcing = NotificationAnnouncementPlayback.isActive()
                )
            ) {
                onLocalMediaPlaybackStarting("local_audio_source_return")
            }
            return
        }

        val target = device
        if (target == null) {
            Log.w(TAG, "Cannot resend A2DP volume without an AirPods device: $reason")
            return
        }
        resendAirPodsAbsoluteVolumeAsRoot(target, reason, generation)
    }

    private fun resendAirPodsAbsoluteVolumeAsRoot(
        target: BluetoothDevice,
        reason: String,
        generation: Long
    ) {
        if (generation != a2dpVolumeResyncGeneration.get() || !isAirPodsA2dpPlaying) return
        val (pulseVolume, volume) = currentA2dpVolumePulse(direct = true)
        audioFeatureScope.launch(Dispatchers.IO) {
            val result = rootAvrcpVolumeController.resend(
                target.address,
                pulseVolume,
                volume,
                reason = reason
            )
            withContext(Dispatchers.Main) {
                if (result.success) {
                    Log.i(
                        TAG,
                        "Root pulsed AirPods device volume=$pulseVolume->$volume: $reason"
                    )
                    lastA2dpVolumeResyncAt = SystemClock.elapsedRealtime()
                    prewarmAirPodsAbsoluteVolumeResync("root volume resync complete")
                } else {
                    Log.w(TAG, "Root AirPods AVRCP resend failed: ${result.output}")
                    if (generation == a2dpVolumeResyncGeneration.get()) {
                        pulseAirPodsAbsoluteVolume(reason)
                    }
                }
            }
        }
    }

    private fun prewarmAirPodsAbsoluteVolumeResync(reason: String) {
        val target = device ?: return
        audioFeatureScope.launch(Dispatchers.IO) {
            val result = rootAvrcpVolumeController.prewarm(target.address, reason)
            if (result.success) {
                Log.i(TAG, "Prewarmed root AirPods volume bridge: $reason")
            } else {
                Log.w(TAG, "Could not prewarm root AirPods volume bridge: ${result.output}")
            }
        }
    }

    internal fun onLocalMediaPlaybackStarting(reason: String = "local_media_playback_start") {
        if (isAirPodsA2dpPlaying || earlyA2dpVolumeResyncInFlight) return
        val target = device ?: return
        val (pulseVolume, volume) = currentA2dpVolumePulse(direct = true)
        earlyA2dpVolumeResyncInFlight = true
        Log.i(TAG, "Triggering prewarmed AirPods volume bridge: $reason")
        audioFeatureScope.launch(Dispatchers.IO) {
            val result = rootAvrcpVolumeController.resend(
                target.address,
                pulseVolume,
                volume,
                awaitPlayback = true,
                reason = reason
            )
            withContext(Dispatchers.Main) {
                earlyA2dpVolumeResyncInFlight = false
                if (result.success) {
                    Log.i(
                        TAG,
                        "Early root pulse restored AirPods device volume=" +
                            "$pulseVolume->$volume"
                    )
                    lastA2dpVolumeResyncAt = SystemClock.elapsedRealtime()
                    prewarmAirPodsAbsoluteVolumeResync("early volume resync complete")
                } else {
                    Log.w(TAG, "Early root AirPods AVRCP resend failed: ${result.output}")
                    if (isAirPodsA2dpPlaying) {
                        pulseAirPodsAbsoluteVolume("early root AVRCP fallback")
                    }
                }
            }
        }
    }

    private fun pulseAirPodsAbsoluteVolume(reason: String) {
        if (!isAirPodsA2dpPlaying) {
            Log.d(TAG, "Skipping A2DP volume pulse while not playing: $reason")
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (now - lastA2dpVolumeResyncAt < A2DP_VOLUME_RESYNC_DEBOUNCE_MS) {
            Log.d(TAG, "Skipping duplicate A2DP volume pulse: $reason")
            return
        }

        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        // AirPods/HyperOS quantizes AVRCP volume to roughly 15 steps. A same-
        // index write, or a one-unit change on fine-volume devices, is filtered
        // before it reaches the earbuds. Pulse exactly one effective step and
        // restore the cached phone value after the first command is delivered.
        val (pulseVolume, volume) = currentA2dpVolumePulse(direct = false)
        lastA2dpVolumeResyncAt = now
        if (pulseVolume == volume) {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
            Log.i(TAG, "Resent AirPods A2DP volume=$volume: $reason")
            return
        }

        audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, pulseVolume, 0)
        Handler(Looper.getMainLooper()).postDelayed({
            // Do not overwrite a real user adjustment made during the pulse.
            if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == pulseVolume) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
                Log.i(
                    TAG,
                    "Restored AirPods A2DP volume=$volume after pulse=$pulseVolume: $reason"
                )
            } else {
                Log.i(TAG, "User changed volume during A2DP resync; not restoring $volume")
            }
        }, A2DP_VOLUME_PULSE_MS)
        Log.i(TAG, "Pulsed AirPods A2DP volume=$pulseVolume from $volume: $reason")
    }

    private fun calculateA2dpVolumePulse(
        volume: Int,
        minimum: Int,
        maximum: Int
    ): Int {
        // AirPods/HyperOS quantizes absolute volume to roughly 15 steps.
        // Move one effective step so the Bluetooth cache cannot discard the
        // following restore as a same-value write.
        val step = ((maximum - minimum) / 15).coerceAtLeast(1)
        return if (volume + step <= maximum) {
            volume + step
        } else {
            (volume - step).coerceAtLeast(minimum)
        }
    }

    private fun currentA2dpVolumePulse(direct: Boolean): Pair<Int, Int> {
        val audioManager = getSystemService(AUDIO_SERVICE) as AudioManager
        val volume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        val minimum = audioManager.getStreamMinVolume(AudioManager.STREAM_MUSIC)
        val maximum = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        val pulse = if (direct) {
            calculateDirectA2dpVolumePulse(volume, minimum, maximum)
        } else {
            calculateA2dpVolumePulse(volume, minimum, maximum)
        }
        return pulse to volume
    }

    private fun calculateDirectA2dpVolumePulse(
        volume: Int,
        minimum: Int,
        maximum: Int
    ): Int {
        val range = maximum - minimum
        if (range <= 0) return volume
        fun toAvrcp(deviceVolume: Int): Int {
            val normalized = (deviceVolume - minimum).coerceIn(0, range)
            return ((normalized.toLong() * 127L + range / 2L) / range).toInt()
        }

        val currentAvrcp = toAvrcp(volume)
        for (candidate in (volume + 1)..maximum) {
            if (toAvrcp(candidate) != currentAvrcp) return candidate
        }
        for (candidate in (volume - 1) downTo minimum) {
            if (toAvrcp(candidate) != currentAvrcp) return candidate
        }
        return volume
    }

    // The main-thread preference listener schedules OFF before the settings write returns.
    internal suspend fun awaitSpatialAudioShutdown(): Boolean {
        // A playback change can replace the pending OFF transition while we wait.
        while (audioFeatureScope.isActive) {
            val pending = spatialAudioTransitionJob ?: break
            pending.join()
            if (pending === spatialAudioTransitionJob) break
        }
        return audioFeatureScope.isActive
    }

    private fun updateSpatialAudioTracking(reason: String) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            Handler(Looper.getMainLooper()).post { updateSpatialAudioTracking(reason) }
            return
        }
        val selectedMode = effectiveSpatialAudioMode()
        val shouldRun = shouldRunSpatialAudio()
        val request = spatialAudioTransitions.begin(selectedMode)
        spatialAudioTransitionJob?.cancel()
        val spatialPreferences = SpatialAudioPreferences(sharedPreferences)
        val capability = spatialPreferences.capability
        if (selectedMode == SpatialAudioMode.OFF &&
            (spatialAudioPlatformOffConfirmed ||
                (!spatialPreferences.enabled && !capability.spatializerAvailable &&
                    !spatialAudioPlatformTouched))
        ) {
            // A disabled feature must not request Root just because playback changes.
            if (isHeadTrackingActive) stopHeadTracking(force = true)
            spatialAudioTransitions.confirm(request)
            return
        }
        val startedAt = SystemClock.elapsedRealtime()
        spatialAudioTransitionJob = audioFeatureScope.launch(Dispatchers.IO) {
            spatialAudioTransitionMutex.withLock {
                coroutineContext.ensureActive()
                withContext(Dispatchers.Main) {
                    if (!spatialAudioTransitions.isCurrent(request)) return@withContext
                    spatialAudioPlatformTouched = true
                    spatialAudioPlatformOffConfirmed = false
                    if (shouldRun) startHeadTracking()
                }
                coroutineContext.ensureActive()
                if (shouldRun) {
                    Log.i(TAG, "Starting spatial tracking: $reason")
                    // UHID must exist before requesting a world-relative platform mode.
                    var state = runInterruptible { spatialAudioController.setMode(SpatialAudioMode.HEAD_TRACKED) }
                    coroutineContext.ensureActive()
                    if (state.error == null && state.actualMode != 1 &&
                        shouldRunSpatialAudio()
                    ) {
                        // HyperOS can keep a previously registered sensor in DISABLED.
                        // Cancellation releases these recovery waits for a newer selection.
                        Log.w(TAG, "Spatializer actual mode stayed ${state.actualMode}; recreating the head tracker")
                        withContext(Dispatchers.Main) {
                            spatialHeadTrackerBridge.stop()
                            HeadTracking.reset()
                        }
                        delay(1500)
                        withContext(Dispatchers.Main) {
                            if (shouldRunSpatialAudio()) startHeadTracking()
                        }
                        delay(2500)
                        coroutineContext.ensureActive()
                        if (!shouldRunSpatialAudio()) return@withLock
                        state = runInterruptible { spatialAudioController.setMode(SpatialAudioMode.HEAD_TRACKED) }
                        coroutineContext.ensureActive()
                    }
                    if (state.supported && state.actualMode != 1) {
                        state = state.copy(error = "系统未进入头部追踪模式，请检查空间音频和头部追踪组件")
                    }
                    completeSpatialAudioTransition(request, state, reason, startedAt)
                } else {
                    val inactiveMode = if (selectedMode == SpatialAudioMode.OFF) {
                        SpatialAudioMode.OFF
                    } else {
                        SpatialAudioMode.FIXED
                    }
                    val state = runInterruptible { spatialAudioController.setMode(inactiveMode) }
                    coroutineContext.ensureActive()
                    withContext(Dispatchers.Main) {
                        if (!spatialAudioTransitions.isCurrent(request)) return@withContext
                        if (inactiveMode == SpatialAudioMode.OFF && state.supported) {
                            spatialAudioPlatformOffConfirmed = true
                            spatialAudioPlatformTouched = false
                        }
                        if (!shouldRunSpatialAudio()) stopHeadTracking(force = true)
                    }
                    completeSpatialAudioTransition(request, state, reason, startedAt)
                }
            }
        }
    }

    private suspend fun completeSpatialAudioTransition(
        request: SpatialAudioModeTransitions.Request,
        state: SpatialAudioRootState,
        reason: String,
        startedAt: Long,
    ) = withContext(Dispatchers.Main) {
        if (!spatialAudioTransitions.isCurrent(request)) return@withContext
        Log.i(TAG, "Spatializer selection=${request.selection} for '$reason': " +
            "enabled=${state.spatializerEnabled}, desired=${state.desiredMode}, " +
            "actual=${state.actualMode}, elapsedMs=${SystemClock.elapsedRealtime() - startedAt}, " +
            "error=${state.error}")
        val spatialPreferences = SpatialAudioPreferences(sharedPreferences)
        if (request.selection == SpatialAudioMode.OFF && !spatialPreferences.enabled) {
            spatialPreferences.recordShutdownResult(state)
        }
        if (state.supported) {
            spatialAudioTransitions.confirm(request)
        } else {
            val capability = spatialPreferences.capability
            if (!spatialPreferences.enabled || !capability.checked ||
                !capability.spatializerAvailable || capability.error != null ||
                SpatialAudioMode.fromPreferences(sharedPreferences) != request.selection ||
                effectiveSpatialAudioMode() != request.selection
            ) return@withContext
            val fallback = spatialAudioTransitions.reject(request) ?: return@withContext
            sharedPreferences.edit {
                putString(SpatialAudioMode.PREFERENCE_KEY, fallback.preferenceValue)
                putString(SpatialAudioPreferences.MODE_ERROR_KEY,
                    state.error ?: "系统未应用所选空间音频模式")
            }
            miLinkBridge?.publishState("spatial audio command failed")
        }
    }

    fun startHeadTracking() {
        isHeadTrackingActive = true
        val useAlternatePackets =
            sharedPreferences.getBoolean("use_alternate_head_tracking_packets", true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && aacpManager.getControlCommandStatus(
                AACPManager.Companion.ControlCommandIdentifiers.OWNS_CONNECTION
            )?.value?.get(0)?.toInt() != 1
        ) {
            Log.w(TAG, "Not taking over ownership for head tracking; tracking might not work")
        } else {
            Log.d(TAG, "Already own the connection; starting head tracking")
        }
        if (useAlternatePackets) {
            aacpManager.sendDataPacket(aacpManager.createAlternateStartHeadTrackingPacket())
        } else {
            aacpManager.sendStartHeadTracking()
        }
        HeadTracking.reset()
        if (shouldRunSpatialAudio()) {
            val trackerMac = device?.address
                ?: macAddress.takeIf { it.isNotBlank() }
                ?: sharedPreferences.getString("mac_address", null)
            if (trackerMac == null) {
                Log.e(TAG, "Cannot start spatial head tracker: no AirPods Bluetooth address")
            } else {
                Log.d(TAG, "Starting spatial head tracker for $trackerMac")
                spatialHeadTrackerBridge.start(trackerMac)
            }
        }
    }

    fun stopHeadTracking(force: Boolean = false) {
        if (!force && shouldRunSpatialAudio()) {
            Log.d(TAG, "Keeping head tracking active for spatial audio")
            return
        }
        val useAlternatePackets =
            sharedPreferences.getBoolean("use_alternate_head_tracking_packets", true)
        if (useAlternatePackets) {
            aacpManager.sendDataPacket(aacpManager.createAlternateStopHeadTrackingPacket())
        } else {
            aacpManager.sendStopHeadTracking()
        }
        isHeadTrackingActive = false
        spatialHeadTrackerBridge.stop()
        gestureDetector?.stopDetection(doNotStop = true)
    }

    @SuppressLint("MissingPermission")
    fun reconnectFromSavedMac() {
        val bluetoothAdapter = getSystemService(BluetoothManager::class.java).adapter
        device = bluetoothAdapter.bondedDevices.find {
            it.address == macAddress
        }
        if (device != null) {
            disconnectedBecauseReversed = false
            CoroutineScope(Dispatchers.IO).launch {
                Log.d(TAG, "connecting to $macAddress")
                connectToSocket(bluetoothAdapter, device!!, manual = true)
                connectAudio(device!!)
            }
        }
    }
}

fun getNextMode(currentMode: Int, configByte: Int, offmodeEnabled: Boolean): Int {
    val enabledModes = buildList {
        if ((configByte and 0x01) != 0 && offmodeEnabled) add(1)
        if ((configByte and 0x04) != 0) add(3)
        if ((configByte and 0x08) != 0) add(4)
        if ((configByte and 0x02) != 0) add(2)
    }
    Log.d(TAG, "currentMode: $currentMode, config: ${configByte.toString(2)}")

    if (enabledModes.isEmpty()) return currentMode

    val currentIndex = enabledModes.indexOf(currentMode)
    val nextIndex = if (currentIndex == -1) 0 else (currentIndex + 1) % enabledModes.size

    return enabledModes[nextIndex]
}
