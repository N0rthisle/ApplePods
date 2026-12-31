package io.github.n0rthisle.applepods.presentation.viewmodel

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.Immutable
import androidx.core.content.edit
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import io.github.n0rthisle.applepods.PREFERENCE_HIDE_FROM_RECENTS
import io.github.n0rthisle.applepods.data.XposedRemotePrefProvider
import io.github.n0rthisle.applepods.notifications.ConnectionIsland
import io.github.n0rthisle.applepods.notifications.ConnectionNotification
import io.github.n0rthisle.applepods.services.NotificationAnnouncementService
import io.github.n0rthisle.applepods.services.ServiceManager
import io.github.n0rthisle.applepods.utils.MediaController.DEFAULT_CONVERSATION_VOLUME_PERCENT
import io.github.n0rthisle.applepods.utils.RootSpatialAudioController
import io.github.n0rthisle.applepods.utils.SpatialAudioMode
import io.github.n0rthisle.applepods.utils.SpatialAudioPreferences
import io.github.n0rthisle.applepods.xiaomifix.XiaomiFixModule.PREFERENCE_NATIVE_CONNECTION_POPUPS
import kotlin.math.roundToInt

private val VALID_THEME_MODES = setOf("system", "light", "dark")

@Immutable
data class AppSettingsUiState(
    val conversationalAwarenessPauseMusicEnabled: Boolean = false,
    val relativeConversationalAwarenessVolumeEnabled: Boolean = true,
    val disconnectWhenNotWearing: Boolean = false,
    val takeoverWhenDisconnected: Boolean = false,
    val takeoverWhenIdle: Boolean = false,
    val takeoverWhenMusic: Boolean = false,
    val takeoverWhenCall: Boolean = false,
    val takeoverWhenRingingCall: Boolean = false,
    val takeoverWhenMediaStart: Boolean = false,
    val useAlternateHeadTrackingPackets: Boolean = true,
    val spatialAudioMode: SpatialAudioMode = SpatialAudioMode.OFF,
    val spatialAudioEnabled: Boolean = false,
    val spatialAudioCapabilityChecked: Boolean = false,
    val spatialAudioHelperAvailable: Boolean = false,
    val spatializerAvailable: Boolean = false,
    val spatialAudioEnabling: Boolean = false,
    val spatialAudioError: String? = null,
    val conversationalAwarenessVolume: Float = DEFAULT_CONVERSATION_VOLUME_PERCENT.toFloat(),
    val vendorIdHook: Boolean = false,
    val connectionSuccessful: Boolean = false,
    val nativeConnectionPopups: Boolean = false,
    val connectionIslandEnabled: Boolean = true,
    val connectionNotificationEnabled: Boolean = false,
    val notificationAnnouncementsEnabled: Boolean = false,
    val hideFromRecents: Boolean = false,
    val themeMode: String = "system",
    val xiaomiTtsAvailable: Boolean = false
)

class AppSettingsViewModel(application: Application) : AndroidViewModel(application) {
    private val sharedPreferences = application.getSharedPreferences("settings", Context.MODE_PRIVATE)

    private val _uiState = MutableStateFlow(AppSettingsUiState())
    val uiState = _uiState.asStateFlow()

    private val xposedRemotePref = XposedRemotePrefProvider.create()
    private val spatialAudioController = RootSpatialAudioController(application)
    private val spatialAudioPreferences = SpatialAudioPreferences(sharedPreferences)
    private var spatialAudioShutdown: Job? = null

    val sharedPrefListener = SharedPreferences.OnSharedPreferenceChangeListener { sharedPref, key ->
        when (key) {
            "connection_successful" ->
                _uiState.update { it.copy(connectionSuccessful = sharedPref.getBoolean(key, false)) }
            "theme_mode" -> _uiState.update {
                it.copy(themeMode = sharedPref.getString(key, "system")
                    ?.takeIf { mode -> mode in VALID_THEME_MODES } ?: "system")
            }
            SpatialAudioMode.PREFERENCE_KEY, "spatial_audio_enabled",
            SpatialAudioPreferences.ENABLED_KEY, SpatialAudioPreferences.CAPABILITY_KEY,
            SpatialAudioPreferences.MODE_ERROR_KEY, null ->
                updateSpatialAudioState()
        }
    }

    init {
        sharedPreferences.registerOnSharedPreferenceChangeListener(sharedPrefListener)
        loadSettings()
        updateSpatialAudioState()
        viewModelScope.launch {
            val available = withContext(Dispatchers.IO) {
                NotificationAnnouncementService.isXiaomiTtsAvailable(getApplication())
            }
            _uiState.update { it.copy(xiaomiTtsAvailable = available) }
        }
        viewModelScope.launch {
            xposedRemotePref.observeBoolean("vendor_id_hook", false)
                .flowOn(Dispatchers.IO)
                .collect { enabled ->
                    _uiState.update { it.copy(vendorIdHook = enabled) }
                }
        }
        viewModelScope.launch {
            xposedRemotePref.observeBoolean(PREFERENCE_NATIVE_CONNECTION_POPUPS, false)
                .flowOn(Dispatchers.IO)
                .collect { enabled ->
                    _uiState.update { it.copy(nativeConnectionPopups = enabled) }
                }
        }
    }

    override fun onCleared() {
        sharedPreferences.unregisterOnSharedPreferenceChangeListener(sharedPrefListener)
    }

    private fun loadSettings() {
        _uiState.update { currentState ->
            currentState.copy(
                conversationalAwarenessPauseMusicEnabled = sharedPreferences.getBoolean("conversational_awareness_pause_music", false),
                relativeConversationalAwarenessVolumeEnabled = sharedPreferences.getBoolean("relative_conversational_awareness_volume", true),
                disconnectWhenNotWearing = sharedPreferences.getBoolean("disconnect_when_not_wearing", false),
                takeoverWhenDisconnected = sharedPreferences.getBoolean("takeover_when_disconnected", false),
                takeoverWhenIdle = sharedPreferences.getBoolean("takeover_when_idle", false),
                takeoverWhenMusic = sharedPreferences.getBoolean("takeover_when_music", false),
                takeoverWhenCall = sharedPreferences.getBoolean("takeover_when_call", false),
                takeoverWhenRingingCall = sharedPreferences.getBoolean("takeover_when_ringing_call", false),
                takeoverWhenMediaStart = sharedPreferences.getBoolean("takeover_when_media_start", false),
                useAlternateHeadTrackingPackets = sharedPreferences.getBoolean("use_alternate_head_tracking_packets", true),
                spatialAudioMode = SpatialAudioMode.fromPreferences(sharedPreferences),
                conversationalAwarenessVolume = sharedPreferences.getInt(
                    "conversational_awareness_volume", DEFAULT_CONVERSATION_VOLUME_PERCENT
                ).toFloat(),
                connectionSuccessful = sharedPreferences.getBoolean("connection_successful", false),
                connectionIslandEnabled = ConnectionIsland.enabled(sharedPreferences),
                connectionNotificationEnabled = sharedPreferences.getBoolean(ConnectionNotification.ENABLED, false),
                notificationAnnouncementsEnabled = sharedPreferences.getBoolean(
                    NotificationAnnouncementService.PREFERENCE_ENABLED,
                    false
                ),
                hideFromRecents = sharedPreferences.getBoolean(
                    PREFERENCE_HIDE_FROM_RECENTS,
                    false
                ),
                themeMode = sharedPreferences.getString("theme_mode", "system")
                    ?.takeIf { it in VALID_THEME_MODES } ?: "system",
            )
        }
    }

    fun setConnectionIslandEnabled(enabled: Boolean) {
        sharedPreferences.edit { putBoolean(ConnectionIsland.KEY, enabled) }
        xposedRemotePref.putBoolean(ConnectionIsland.KEY, enabled)
        _uiState.update { it.copy(connectionIslandEnabled = enabled) }
    }

    fun setConnectionNotificationEnabled(enabled: Boolean) {
        sharedPreferences.edit { putBoolean(ConnectionNotification.ENABLED, enabled) }
        _uiState.update { it.copy(connectionNotificationEnabled = enabled) }
    }

    fun setNotificationAnnouncementsEnabled(enabled: Boolean) {
        sharedPreferences.edit {
            putBoolean(NotificationAnnouncementService.PREFERENCE_ENABLED, enabled)
        }
        _uiState.update { it.copy(notificationAnnouncementsEnabled = enabled) }
        if (enabled) NotificationAnnouncementService.resumeIfEnabled(getApplication())
    }

    fun setHideFromRecents(enabled: Boolean) {
        sharedPreferences.edit {
            putBoolean(PREFERENCE_HIDE_FROM_RECENTS, enabled)
        }
        _uiState.update { it.copy(hideFromRecents = enabled) }
    }

    fun setConversationalAwarenessPauseMusicEnabled(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("conversational_awareness_pause_music", enabled) }
        _uiState.update { it.copy(conversationalAwarenessPauseMusicEnabled = enabled) }
    }

    fun setRelativeConversationalAwarenessVolumeEnabled(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("relative_conversational_awareness_volume", enabled) }
        _uiState.update { it.copy(relativeConversationalAwarenessVolumeEnabled = enabled) }
    }

    fun setDisconnectWhenNotWearing(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("disconnect_when_not_wearing", enabled) }
        _uiState.update { it.copy(disconnectWhenNotWearing = enabled) }
    }

    fun setTakeoverWhenDisconnected(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("takeover_when_disconnected", enabled) }
        _uiState.update { it.copy(takeoverWhenDisconnected = enabled) }
    }

    fun setTakeoverWhenIdle(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("takeover_when_idle", enabled) }
        _uiState.update { it.copy(takeoverWhenIdle = enabled) }
    }

    fun setTakeoverWhenMusic(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("takeover_when_music", enabled) }
        _uiState.update { it.copy(takeoverWhenMusic = enabled) }
    }

    fun setTakeoverWhenCall(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("takeover_when_call", enabled) }
        _uiState.update { it.copy(takeoverWhenCall = enabled) }
    }

    fun setTakeoverWhenRingingCall(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("takeover_when_ringing_call", enabled) }
        _uiState.update { it.copy(takeoverWhenRingingCall = enabled) }
    }

    fun setTakeoverWhenMediaStart(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("takeover_when_media_start", enabled) }
        _uiState.update { it.copy(takeoverWhenMediaStart = enabled) }
    }

    fun setUseAlternateHeadTrackingPackets(enabled: Boolean) {
        sharedPreferences.edit { putBoolean("use_alternate_head_tracking_packets", enabled) }
        _uiState.update { it.copy(useAlternateHeadTrackingPackets = enabled) }
    }

    private fun updateSpatialAudioState() {
        val capability = spatialAudioPreferences.capability
        _uiState.update {
            it.copy(
                spatialAudioEnabled = spatialAudioPreferences.enabled,
                spatialAudioMode = SpatialAudioMode.fromPreferences(sharedPreferences),
                spatialAudioCapabilityChecked = capability.checked,
                spatialAudioHelperAvailable = capability.helperAvailable,
                spatializerAvailable = capability.spatializerAvailable && capability.error == null,
                spatialAudioError = capability.error ?:
                    sharedPreferences.getString(SpatialAudioPreferences.MODE_ERROR_KEY, null),
            )
        }
    }

    fun setSpatialAudioEnabled(enabled: Boolean) {
        if (_uiState.value.spatialAudioEnabling) return
        if (enabled == spatialAudioPreferences.enabled &&
            (!enabled || spatialAudioPreferences.capability.checked)
        ) return
        if (!enabled) {
            // Close the app and MiLink gate immediately, preserving the preferred mode.
            spatialAudioPreferences.setEnabled(false)
            spatialAudioShutdown = viewModelScope.launch {
                if (ServiceManager.getService()?.awaitSpatialAudioShutdown() == true) return@launch
                val result = withContext(Dispatchers.IO) {
                    spatialAudioController.setMode(SpatialAudioMode.OFF)
                }
                spatialAudioPreferences.recordShutdownResult(result)
            }
            return
        }

        _uiState.update { it.copy(spatialAudioEnabling = true, spatialAudioError = null) }
        viewModelScope.launch {
            spatialAudioShutdown?.join()
            sharedPreferences.edit { remove(SpatialAudioPreferences.MODE_ERROR_KEY) }
            val result = withContext(Dispatchers.IO) {
                val capability = spatialAudioController.query()
                spatialAudioPreferences.saveCapability(capability)
                if (capability.supported) {
                    val storedMode = SpatialAudioMode.preferredFromPreferences(sharedPreferences)
                    val mode = when {
                        storedMode == SpatialAudioMode.OFF -> SpatialAudioMode.FIXED
                        storedMode == SpatialAudioMode.HEAD_TRACKED && !capability.helperAvailable ->
                            SpatialAudioMode.FIXED
                        else -> storedMode
                    }
                    val applied = spatialAudioController.setMode(
                        if (mode == SpatialAudioMode.HEAD_TRACKED) SpatialAudioMode.FIXED else mode
                    )
                    if (applied.supported) {
                        sharedPreferences.edit {
                            putString(SpatialAudioMode.PREFERENCE_KEY, mode.preferenceValue)
                            putBoolean(SpatialAudioPreferences.ENABLED_KEY, true)
                            remove("spatial_audio_enabled")
                        }
                    } else {
                        spatialAudioPreferences.saveCapability(applied)
                        spatialAudioController.setMode(SpatialAudioMode.OFF)
                    }
                    applied
                } else capability
            }
            if (!result.supported) spatialAudioPreferences.setEnabled(false)
            updateSpatialAudioState()
            _uiState.update {
                it.copy(spatialAudioEnabling = false, spatialAudioError = result.error)
            }
        }
    }

    fun setSpatialAudioMode(mode: SpatialAudioMode) {
        val state = _uiState.value
        if (state.spatialAudioEnabling || !spatialAudioPreferences.enabled ||
            !state.spatialAudioCapabilityChecked || !state.spatializerAvailable ||
            (mode == SpatialAudioMode.HEAD_TRACKED && !state.spatialAudioHelperAvailable) ||
            mode == state.spatialAudioMode
        ) return
        // Selection is immediate. The Service applies it once and reports a failed
        // transition through the same preferences, without blocking the controls.
        sharedPreferences.edit {
            putString(SpatialAudioMode.PREFERENCE_KEY, mode.preferenceValue)
            remove(SpatialAudioPreferences.MODE_ERROR_KEY)
            remove("spatial_audio_enabled")
        }
        updateSpatialAudioState()
    }

    fun setConversationalAwarenessVolume(volume: Float) {
        sharedPreferences.edit { putInt("conversational_awareness_volume", volume.roundToInt()) }
        _uiState.update { it.copy(conversationalAwarenessVolume = volume) }
    }

    fun setVendorIdHook(enabled: Boolean) {
        xposedRemotePref.putBoolean("vendor_id_hook", enabled)
        _uiState.update { it.copy(vendorIdHook = enabled) }
    }

    fun setNativeConnectionPopups(enabled: Boolean) {
        xposedRemotePref.putBoolean(PREFERENCE_NATIVE_CONNECTION_POPUPS, enabled)
    }

    fun setThemeMode(mode: String) {
        require(mode in listOf("system", "light", "dark"))
        sharedPreferences.edit { putString("theme_mode", mode) }
        _uiState.update { it.copy(themeMode = mode) }
    }
}
