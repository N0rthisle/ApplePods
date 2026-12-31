package io.github.n0rthisle.applepods.utils

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import org.json.JSONObject
import java.util.Base64
import kotlin.system.exitProcess

internal enum class AudioRequest { CONNECT, RELEASE, DISCONNECT, STATUS }
internal enum class ProfileAction { ALLOW, FORBID, CONNECT, DISCONNECT, NONE }

// Android persists policy changes. Restore only profiles disabled by ApplePods.
internal fun profileAction(request: AudioRequest, policy: Int, owned: Boolean, state: Int): ProfileAction {
    val linked = state == BluetoothProfile.STATE_CONNECTED || state == BluetoothProfile.STATE_CONNECTING
    return when (request) {
        AudioRequest.STATUS -> ProfileAction.NONE
        AudioRequest.CONNECT -> when {
            policy == 0 && owned -> ProfileAction.ALLOW
            policy == 0 || linked -> ProfileAction.NONE
            else -> ProfileAction.CONNECT
        }
        AudioRequest.RELEASE, AudioRequest.DISCONNECT -> when {
            request == AudioRequest.RELEASE && policy == 100 -> ProfileAction.FORBID
            linked -> ProfileAction.DISCONNECT
            else -> ProfileAction.NONE
        }
    }
}

/** Short-lived, non-exported app_process entry point. No socket or writable executable. */
@SuppressLint("MissingPermission", "DiscouragedPrivateApi")
internal object BluetoothRootCommand {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            check(Process.myUid() == 0)
            if (Looper.getMainLooper() == null) Looper.prepareMainLooper()
            val context = AvrcpVolumeRootCommand.getSystemContext()
            AvrcpVolumeRootCommand.initializeBluetoothFramework()
            val adapter = context.getSystemService(BluetoothManager::class.java).adapter
            if (args[0] == "address") {
                println("address=${adapter.address}")
                exitProcess(0)
            }
            val device = adapter.getRemoteDevice(args[1])
            check(device.bondState == BluetoothDevice.BOND_BONDED)
            if (args[0] == "alias") {
                val name = String(Base64.getUrlDecoder().decode(args[2]), Charsets.UTF_8)
                require(name.isNotBlank() && name.toByteArray().size <= 248)
                exitProcess(if (device.setAlias(name) == 0) 0 else 1)
            }
            if (args[0] == "metadata") {
                val data = JSONObject(String(Base64.getUrlDecoder().decode(args[2]), Charsets.UTF_8))
                val user = UserHandle.getUserHandleForUid(args[3].toInt())
                exitProcess(if (updateMetadata(context, device, data, user)) 0 else 1)
            }
            profiles(context, adapter, device, AudioRequest.valueOf(args[0]), args[2].toInt())
        } catch (error: Throwable) {
            System.err.println("BluetoothRootCommand: ${error.cause ?: error}")
            exitProcess(1)
        }
    }

    private fun profiles(
        context: Context, adapter: BluetoothAdapter, device: BluetoothDevice,
        request: AudioRequest, owned: Int,
    ) {
        val pending = mutableSetOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)
        var failed = false
        fun finish(id: Int, success: Boolean) {
            pending.remove(id)
            if (!success) failed = true
            if (pending.isEmpty()) exitProcess(if (failed) 1 else 0)
        }
        val listener = object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(id: Int, proxy: BluetoothProfile) {
                val ok = runCatching {
                    val type = BluetoothDevice::class.java
                    val policy = proxy.javaClass.getMethod("getConnectionPolicy", type).invoke(proxy, device) as Int
                    val state = proxy.getConnectionState(device)
                    val action = profileAction(request, policy, owned and id != 0, state)
                    // Reserve the restore bit before the Binder call, including on a timeout.
                    if (action == ProfileAction.FORBID) println("reserve=$id")
                    val success = when (action) {
                        ProfileAction.ALLOW, ProfileAction.FORBID -> {
                            val value = if (action == ProfileAction.ALLOW) 100 else 0
                            proxy.javaClass.getMethod("setConnectionPolicy", type, Int::class.java)
                                .invoke(proxy, device, value) == true
                        }
                        ProfileAction.CONNECT, ProfileAction.DISCONNECT -> {
                            val name = if (action == ProfileAction.CONNECT) "connect" else "disconnect"
                            proxy.javaClass.getMethod(name, type).invoke(proxy, device) == true
                        }
                        ProfileAction.NONE -> true
                    }
                    if (request == AudioRequest.CONNECT && success && (policy != 0 || action == ProfileAction.ALLOW)) {
                        println("restored=$id")
                    }
                    println("profile=$id policy=$policy state=$state action=$action success=$success")
                    success
                }.onFailure { System.err.println("profile=$id error=${it.cause ?: it}") }.getOrDefault(false)
                adapter.closeProfileProxy(id, proxy)
                finish(id, ok)
            }
            override fun onServiceDisconnected(id: Int) = Unit
        }
        Handler(Looper.getMainLooper()).postDelayed({ exitProcess(2) }, 4000)
        pending.toList().forEach { if (!adapter.getProfileProxy(context, listener, it)) finish(it, false) }
        Looper.loop()
    }

    private fun updateMetadata(context: Context, device: BluetoothDevice, data: JSONObject, user: UserHandle): Boolean {
        var success = true
        for (key in data.keys()) {
            val id = key.toInt()
            require(id in 0..1 || id in 4..5 || id in 7..15 || id in 17..19 || id in 21..23)
            val bytes = data.getString(key).toByteArray()
            require(bytes.size <= 2048)
            if (!SystemApisUtils.setMetadata(device, id, bytes)) {
                System.err.println("metadata failed key=$id")
                success = false
            }
        }
        val level = listOf(data.optInt("18", -1), data.optInt("10", -1), data.optInt("11", -1)).filter { it in 0..100 }.minOrNull()
            ?: return success
        val vendor = Intent(BluetoothHeadset.ACTION_VENDOR_SPECIFIC_HEADSET_EVENT).apply {
            putExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD, "+IPHONEACCEV")
            putExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_CMD_TYPE, BluetoothHeadset.AT_CMD_TYPE_SET)
            putExtra(BluetoothHeadset.EXTRA_VENDOR_SPECIFIC_HEADSET_EVENT_ARGS, arrayOf<Any>(1, 1, level))
            putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            addCategory("${BluetoothHeadset.VENDOR_SPECIFIC_HEADSET_EVENT_COMPANY_ID_CATEGORY}.76")
        }
        val battery = Intent("android.bluetooth.device.action.BATTERY_LEVEL_CHANGED").apply {
            putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            putExtra("android.bluetooth.device.extra.BATTERY_LEVEL", level)
        }
        val widget = Intent("batterywidget.impl.action.update_bluetooth_data").apply {
            setPackage("com.google.android.settings.intelligence")
            putExtra(battery.action, battery)
        }
        for (intent in listOf(vendor, battery, widget)) {
            try {
                context.sendBroadcastAsUser(intent, user, Manifest.permission.BLUETOOTH_CONNECT)
            } catch (e: Exception) {
                System.err.println("broadcast=${intent.action} error=$e")
                success = false
            }
        }
        return success
    }
}
