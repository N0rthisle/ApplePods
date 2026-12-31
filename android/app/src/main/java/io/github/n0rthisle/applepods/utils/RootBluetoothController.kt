package io.github.n0rthisle.applepods.utils

import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.SystemClock
import android.util.Log
import io.github.n0rthisle.applepods.data.Battery
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import org.json.JSONObject
import java.util.Base64

internal fun batteryMetadata(samples: List<Battery>): Map<Int, String> = buildMap {
    for (sample in samples) {
        if (sample.level !in 0..100 || sample.status == BatteryStatus.DISCONNECTED) continue
        val key = when (sample.component) {
            BatteryComponent.HEADPHONES -> 18
            BatteryComponent.LEFT -> 10
            BatteryComponent.RIGHT -> 11
            BatteryComponent.CASE -> 12
            else -> continue
        }
        put(key, sample.level.toString())
        val chargingKey = if (sample.component == BatteryComponent.HEADPHONES) 19 else key + 3
        put(chargingKey, (sample.status == BatteryStatus.CHARGING || sample.status == BatteryStatus.OPTIMIZED_CHARGING).toString())
    }
}

internal fun validLocalAddress(address: String) = BluetoothAdapter.checkBluetoothAddress(address) &&
    address != "02:00:00:00:00:00" && address != "00:00:00:00:00:00"

internal class RootBluetoothController(context: Context) {
    private val apk = context.applicationInfo.sourceDir
    private val uid = context.applicationInfo.uid
    private val prefs = context.getSharedPreferences("bluetooth_profile_restore", Context.MODE_PRIVATE)
    @Volatile private var retryAt = 0L

    private fun execute(vararg args: String): DiagnosticCommandResult {
        if (SystemClock.elapsedRealtime() < retryAt && RootAccessState.status.value != RootAccess.GRANTED) {
            return DiagnosticCommandResult("", failure = "root unavailable")
        }
        val command = rootApkCommand(apk, BluetoothRootCommand::class.java, *args)
        val result = runDiagnosticCommand(listOf("su", "-c", command), timeoutMillis = 6000)
        if (!result.succeeded) {
            retryAt = SystemClock.elapsedRealtime() + 30_000
            Log.w("ApplePodsBluetooth", "${args.first()} failed: ${result.report().takeLast(500)}")
        }
        return result
    }

    fun localAddress(): String {
        val result = execute("address")
        return result.output.lineSequence().filter { it.startsWith("address=") }
            .map { it.substringAfter('=').trim().uppercase() }.firstOrNull(::validLocalAddress).orEmpty()
    }

    // Called on the service's serialized audio worker. A2DP=2 and HEADSET=1 are independent bits.
    fun audio(address: String, request: AudioRequest): Boolean {
        val previous = prefs.getInt(address, 0)
        val result = execute(request.name, address, previous.toString())
        var mask = previous
        result.output.lineSequence().forEach { line ->
            val bit = line.substringAfter('=').toIntOrNull()
            if (bit == BluetoothProfile.HEADSET || bit == BluetoothProfile.A2DP) {
                if (line.startsWith("reserve=")) mask = mask or bit
                if (line.startsWith("restored=")) mask = mask and bit.inv()
            }
            if (line.startsWith("profile=")) Log.i("AirPodsConnectionTrace", "request=$request $line")
        }
        if (previous != mask) prefs.edit().putInt(address, mask).commit()
        return result.succeeded
    }

    fun headsetConnected(address: String): Boolean =
        execute(AudioRequest.STATUS.name, address, "0").output.lineSequence().any {
            it.startsWith("profile=${BluetoothProfile.HEADSET} ") && it.contains(" state=${BluetoothProfile.STATE_CONNECTED} ")
        }

    fun rename(address: String, name: String) {
        execute("alias", address, Base64.getUrlEncoder().encodeToString(name.toByteArray()))
    }

    fun publish(address: String, metadata: Map<Int, String>): Boolean {
        val json = JSONObject().apply { metadata.forEach { (key, value) -> put(key.toString(), value) } }
        val payload = Base64.getUrlEncoder().encodeToString(json.toString().toByteArray())
        return execute("metadata", address, payload, uid.toString()).succeeded
    }
}
