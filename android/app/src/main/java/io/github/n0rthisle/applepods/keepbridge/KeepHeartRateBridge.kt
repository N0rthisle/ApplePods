package io.github.n0rthisle.applepods.keepbridge

import android.content.Context
import android.content.Intent
import io.github.n0rthisle.applepods.bluetooth.AirPodsHeartRateSample

/**
 * Publishes validated AirPods heart-rate state only to Keep. The receiving dynamic receiver
 * requires [PERMISSION], so another application cannot spoof samples into the virtual BLE bridge.
 */
object KeepHeartRateBridge {
    const val APPLEPODS_PACKAGE = "io.github.n0rthisle.applepods"
    const val KEEP_PACKAGE = "com.gotokeep.keep"
    const val ACTION_STATE =
        "io.github.n0rthisle.applepods.action.KEEP_HEART_RATE_STATE"
    const val ACTION_STATE_REQUEST =
        "io.github.n0rthisle.applepods.action.KEEP_HEART_RATE_STATE_REQUEST"
    const val ACTION_HEART_RATE_LEASE =
        "io.github.n0rthisle.applepods.action.KEEP_HEART_RATE_LEASE"
    const val PERMISSION =
        "io.github.n0rthisle.applepods.permission.HEART_RATE_BRIDGE"

    const val EXTRA_ENABLED = "enabled"
    const val EXTRA_STREAMING = "streaming"
    const val EXTRA_BPM = "bpm"
    const val EXTRA_SEQUENCE = "sequence"
    const val EXTRA_RECEIVED_AT_MILLIS = "received_at_millis"
    const val EXTRA_DEVICE_NAME = "device_name"
    const val EXTRA_BATTERY_LEVEL = "battery_level"
    const val EXTRA_BRIDGE_TOKEN = "bridge_token"
    const val EXTRA_HRM_AVAILABLE = "hrm_available"
    const val EXTRA_LEASE_ACTION = "lease_action"
    const val EXTRA_LEASE_REASON = "lease_reason"

    const val LEASE_ACTION_ACQUIRE = "acquire"
    const val LEASE_ACTION_RENEW = "renew"
    const val LEASE_ACTION_RELEASE = "release"

    const val LEASE_TTL_MILLIS = 45_000L
    const val LEASE_RENEW_INTERVAL_MILLIS = 15_000L
    const val LEASE_RELEASE_GRACE_MILLIS = 5_000L

    fun publish(
        context: Context,
        enabled: Boolean,
        streaming: Boolean,
        sample: AirPodsHeartRateSample?,
        deviceName: String? = null,
        batteryLevel: Int = -1,
        bridgeToken: String? = null,
        hrmAvailable: Boolean = false
    ) {
        val intent = Intent(ACTION_STATE)
            .setPackage(KEEP_PACKAGE)
            .putExtra(EXTRA_ENABLED, enabled)
            .putExtra(EXTRA_STREAMING, streaming)
            .putExtra(EXTRA_BPM, sample?.bpm ?: -1)
            .putExtra(EXTRA_SEQUENCE, sample?.sequence ?: -1L)
            .putExtra(EXTRA_RECEIVED_AT_MILLIS, sample?.receivedAtMillis ?: -1L)
            .putExtra(
                EXTRA_DEVICE_NAME,
                VirtualHeartRateBleSpec.sanitizeDeviceName(deviceName)
            )
            .putExtra(EXTRA_BATTERY_LEVEL, batteryLevel)
            .putExtra(EXTRA_HRM_AVAILABLE, hrmAvailable)
            .apply {
                if (!bridgeToken.isNullOrEmpty()) {
                    putExtra(EXTRA_BRIDGE_TOKEN, bridgeToken)
                }
            }
        context.sendBroadcast(intent)
    }
}
