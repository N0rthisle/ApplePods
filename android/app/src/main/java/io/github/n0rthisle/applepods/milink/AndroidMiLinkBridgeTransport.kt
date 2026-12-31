/*
 * LibrePods - AirPods liberated from Apple's ecosystem
 * Copyright (C) 2025 LibrePods contributors
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package io.github.n0rthisle.applepods.milink

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.edit
import java.util.UUID

/** Keeps the existing exported broadcast handshake and private, persistent token. */
internal class AndroidMiLinkBridgeTransport(private val context: Context) : MiLinkBridgeTransport {
    private var receiver: BroadcastReceiver? = null

    override fun registerReceiver(onRequest: (MiLinkBridgeRequest) -> Unit) {
        check(receiver == null)
        val listener = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                intent ?: return
                val modeKey = if (intent.action == MiLinkAirPodsBridgeContract.ACTION_SET_ANC) {
                    MiLinkAirPodsBridgeContract.EXTRA_ANC_MODE
                } else {
                    MiLinkAirPodsBridgeContract.EXTRA_SPATIAL_AUDIO_MODE
                }
                onRequest(MiLinkBridgeRequest(
                    action = intent.action,
                    protocolVersion = intent.getIntExtra(MiLinkAirPodsBridgeContract.EXTRA_PROTOCOL_VERSION, -1),
                    token = intent.getStringExtra(MiLinkAirPodsBridgeContract.EXTRA_TOKEN),
                    address = intent.getStringExtra(MiLinkAirPodsBridgeContract.EXTRA_ADDRESS),
                    mode = intent.getIntExtra(modeKey, -1),
                ))
            }
        }
        context.registerReceiver(listener, IntentFilter().apply {
            addAction(MiLinkAirPodsBridgeContract.ACTION_REQUEST_STATE)
            addAction(MiLinkAirPodsBridgeContract.ACTION_SET_ANC)
            addAction(MiLinkAirPodsBridgeContract.ACTION_SET_SPATIAL_AUDIO)
        }, Context.RECEIVER_EXPORTED)
        receiver = listener
    }

    override fun unregisterReceiver() {
        val listener = receiver ?: return
        receiver = null
        context.unregisterReceiver(listener)
    }

    override fun sendState(extras: Map<String, Any>) {
        context.sendBroadcast(Intent(MiLinkAirPodsBridgeContract.ACTION_STATE_CHANGED).apply {
            setPackage(MiLinkAirPodsBridgeContract.MI_LINK_PACKAGE)
            addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
            extras.forEach { (key, value) ->
                when (value) {
                    is String -> putExtra(key, value)
                    is Int -> putExtra(key, value)
                    is Boolean -> putExtra(key, value)
                    else -> error("Unsupported MiLink state field: $key")
                }
            }
        })
    }

    @Synchronized
    fun getToken(): String {
        val prefs = context.getSharedPreferences("milink_airpods_bridge", Context.MODE_PRIVATE)
        return prefs.getString("token", null) ?: UUID.randomUUID().toString().also { token ->
            prefs.edit { putString("token", token) }
        }
    }
}
