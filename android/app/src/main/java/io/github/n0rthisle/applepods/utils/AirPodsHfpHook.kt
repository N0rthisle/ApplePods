package io.github.n0rthisle.applepods.utils

import android.bluetooth.BluetoothDevice
import android.util.Log
import io.github.libxposed.api.XposedModule

internal object AirPodsHfpHook {
    private const val TAG = "ApplePodsHook"
    private val affectedDeviceId = Regex("0{0,2}4C-2027-[0-9A-F]{4}", RegexOption.IGNORE_CASE)

    private fun logDiagnostic(module: XposedModule, priority: Int, message: String, error: Throwable? = null) {
        if (error == null) {
            Log.println(priority, TAG, message)
            module.log(priority, TAG, message)
        } else {
            Log.println(priority, TAG, "$message\n${Log.getStackTraceString(error)}")
            module.log(priority, TAG, message, error)
        }
    }

    fun install(module: XposedModule, classLoader: ClassLoader) {
        runCatching {
            val stateMachine = Class.forName(
                "com.android.bluetooth.hfp.HeadsetStateMachine", false, classLoader,
            )
            val processAtXapl = stateMachine.getDeclaredMethod(
                "processAtXapl", Array<Any>::class.java, BluetoothDevice::class.java,
            )
            val nativeInterface = Class.forName(
                "com.android.bluetooth.hfp.HeadsetNativeInterface", false, classLoader,
            )
            val atResponseString = nativeInterface.getDeclaredMethod(
                "atResponseString", BluetoothDevice::class.java, String::class.java,
            )
            check(processAtXapl.returnType == Void.TYPE &&
                atResponseString.returnType == Boolean::class.javaPrimitiveType)

            val xaplDevice = ThreadLocal<BluetoothDevice>()
            // Keep the response call interceptable if ART has inlined it into the handshake.
            if (!module.deoptimize(processAtXapl)) {
                logDiagnostic(module, Log.WARN, "Could not deoptimize the HFP XAPL handler")
            }
            module.hook(atResponseString).intercept { chain ->
                val device = xaplDevice.get()
                if (device == null || device != chain.args[0] || chain.args[1] != "+XAPL=iPhone,2") {
                    return@intercept chain.proceed()
                }

                // Decline Apple-specific battery reports while letting the system finish the HFP handshake.
                chain.proceed(arrayOf(chain.args[0], "+XAPL=iPhone,0")).also { sent ->
                    logDiagnostic(module, Log.INFO, "AirPods HFP XAPL battery reporting declined (sent=$sent)")
                }
            }
            module.hook(processAtXapl).intercept { chain ->
                val args = chain.args[0] as? Array<*>
                val deviceId = args?.getOrNull(0) as? String
                val previous = xaplDevice.get()
                val matches = args?.size == 2 && args[1] is Int &&
                    deviceId != null && affectedDeviceId.matches(deviceId)

                xaplDevice.set(if (matches) chain.args[1] as? BluetoothDevice else null)
                try {
                    chain.proceed()
                } finally {
                    if (previous == null) xaplDevice.remove() else xaplDevice.set(previous)
                }
            }
            logDiagnostic(module, Log.INFO, "AirPods HFP XAPL compatibility hook installed")
        }.onFailure { error ->
            logDiagnostic(module, Log.WARN, "AirPods HFP XAPL compatibility hook unavailable", error)
        }
    }
}
