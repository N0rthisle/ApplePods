package io.github.n0rthisle.applepods.xiaomifix

import android.annotation.SuppressLint
import android.app.Activity
import android.app.ActivityOptions
import android.app.Instrumentation
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.util.Log
import androidx.annotation.RequiresApi
import io.github.n0rthisle.applepods.BuildConfig
import java.lang.reflect.Field
import java.util.IdentityHashMap

internal class NativeBottomPopupPreview(private val module: XiaomiFixModule) {
    private class Preview(val device: BluetoothDevice, val battery: NativePopupBattery) {
        var serviceConnection: ServiceConnection? = null

        fun deviceState() = arrayOf(
            battery.levelText(0), battery.levelText(1), battery.levelText(2),
            "false", "false",
            battery.charging[0].toString(), battery.charging[1].toString(),
            battery.charging[2].toString(), device.address, BluetoothProfile.STATE_CONNECTED.toString(), "",
        )
    }

    private class ConnectionPopup(val controller: Any) {
        var connectedState: Preview? = null
    }

    private val previews = IdentityHashMap<Activity, Preview>()
    private val connectionPopups = IdentityHashMap<Activity, ConnectionPopup>()
    private val creating = ThreadLocal<Preview>()
    private var dynamicResources: Field? = null

    fun install() {
        if (Build.VERSION.SDK_INT < 35) return
        runCatching {
            val instrument = Instrumentation::class.java
            val create = instrument.getMethod("callActivityOnCreate", Activity::class.java, Bundle::class.java)
            module.hook(create).intercept { chain ->
                val activity = chain.args[0] as Activity
                if (activity.javaClass.name != ACTIVITY || activity.intent.action != XiaomiFixModule.FAST_CONNECT_AIRPODS) {
                    return@intercept chain.proceed()
                }

                val dynamic = runCatching {
                    installRendererHooks(requireNotNull(activity.javaClass.classLoader), activity.application)
                }.onFailure { Log.w(TAG, "Native popup renderer is unavailable", it) }.getOrNull()
                if (!activity.intent.hasExtra(EXTRA_PREVIEW_DEADLINE)) return@intercept chain.proceed()
                val preview = runCatching { readRequest(activity) }
                    .onFailure { Log.w(TAG, "Could not read native popup request", it) }.getOrNull()
                if (preview == null || dynamic == null) {
                    Log.w(TAG, "Native popup preview could not be opened")
                    activity.intent = Intent().setComponent(activity.componentName)
                    activity.finish()
                    return@intercept chain.proceed()
                }

                val originalDynamic = dynamic.getBoolean(null)
                previews[activity] = preview
                creating.set(preview)
                try {
                    chain.proceed()
                } finally {
                    creating.remove()
                    dynamic.setBoolean(null, originalDynamic)
                }
            }
            val destroy = instrument.getMethod("callActivityOnDestroy", Activity::class.java)
            module.hook(destroy).intercept { chain ->
                try {
                    chain.proceed()
                } finally {
                    previews.remove(chain.args[0])
                    connectionPopups.remove(chain.args[0])
                }
            }
        }.onFailure { Log.w(TAG, "Could not attach native bottom popup preview", it) }
    }

    @RequiresApi(35)
    private fun readRequest(activity: Activity): Preview? {
        val caller = activity.initialCaller
        if (caller.`package` != NATIVE_POPUP_HOST_PACKAGE || caller.uid != Process.myUid()) return null
        val request = activity.intent
        if (SystemClock.elapsedRealtime() > request.getLongExtra(EXTRA_PREVIEW_DEADLINE, -1)) return null
        val device = request.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            ?: return null
        if (device.address != request.getStringExtra(EXTRA_ADDRESS) ||
            !isNativePopupDeviceConnected(device)
        ) return null
        return Preview(device, NativePopupBattery.read(request) ?: return null)
    }

    private fun installRendererHooks(loader: ClassLoader, context: Context): Field {
        dynamicResources?.let { return it }
        val controller = Class.forName("$PREFIX.airpods.MiuiAirPodsFastConnectController", false, loader)
        val model = Class.forName("$PREFIX.airpods.AirPodsInfo", false, loader)
        val dynamic = Class.forName("$PREFIX.Constants", false, loader)
            .getDeclaredField("ENABLE_DYNAMIC_RESOURCE").apply { isAccessible = true }
        val activityField = requireNotNull(controller.superclass).getDeclaredField("mActivityContext")
            .apply { isAccessible = true }
        val onControllerCreate = controller.getMethod("onActivityCreate")
        val airPodsInfo = controller.getDeclaredField("mAirPodsInfo").apply { isAccessible = true }
        val connectedDialog = controller.getDeclaredMethod("goToSuitableDialog", Int::class.javaPrimitiveType)
            .apply { isAccessible = true }
        val buildStatus = model.getMethod("buildPodsStatus", String::class.java)
        val readState = controller.getMethod("getAirPodsState", String::class.java)
        val notifyActivity = controller.getDeclaredMethod(
            "notifyActivityIsFront", Long::class.javaPrimitiveType, Boolean::class.javaPrimitiveType,
        )
        val setConnectState = model.getMethod("setConnectState", Int::class.javaPrimitiveType)
        val bind = ContextWrapper::class.java.getMethod(
            "bindService", Intent::class.java, ServiceConnection::class.java, Int::class.javaPrimitiveType,
        )
        val unbind = ContextWrapper::class.java.getMethod("unbindService", ServiceConnection::class.java)

        module.hook(onControllerCreate).intercept { chain ->
            val result = chain.proceed()
            val owner = chain.thisObject ?: return@intercept result
            val activity = activityField.get(owner) as? Activity ?: return@intercept result
            if (!activity.isFinishing &&
                activity.intent.action == XiaomiFixModule.FAST_CONNECT_AIRPODS && !previews.containsKey(activity)
            ) {
                connectionPopups[activity] = ConnectionPopup(owner)
                activity.intent.getStringExtra(EXTRA_ADDRESS)?.let { address ->
                    val request = Intent(ACTION_REQUEST_CONNECTED_STATE).setPackage(NATIVE_POPUP_HOST_PACKAGE)
                        .putExtra(EXTRA_ADDRESS, address)
                    runCatching { activity.sendBroadcast(request) }
                        .onFailure { Log.w(TAG, "Could not request the open AirPods popup battery", it) }
                }
            }
            result
        }
        module.hook(buildStatus).intercept { chain ->
            val status = chain.proceed()
            val preview = creating.get()
            if (preview != null && chain.args[0] == preview.device.address) {
                setConnectState.invoke(status, BluetoothProfile.STATE_CONNECTED)
            }
            status
        }
        module.hook(readState).intercept { chain ->
            val activity = activityField.get(chain.thisObject) as? Activity
            val connected = previews[activity] ?: connectionPopups[activity]?.connectedState
            if (connected == null || chain.args[0] != connected.device.address) {
                chain.proceed()
            } else if (!runCatching { isNativePopupDeviceConnected(connected.device) }.getOrDefault(false)) {
                if (previews.containsKey(activity)) activity?.finish()
                chain.proceed()
            } else {
                connected.deviceState()
            }
        }
        module.hook(notifyActivity).intercept { chain ->
            val activity = activityField.get(chain.thisObject) as? Activity
            if (activity != null && previews.containsKey(activity)) null else chain.proceed()
        }
        // The connected dialog gets its state from getAirPodsState above. Only the preview
        // skips the fast-connect service binding, which can restart scanning or pair a device.
        module.hook(bind).intercept { chain ->
            val preview = previews[chain.thisObject as? Activity]
            val intent = chain.args[0] as? Intent
            if (preview != null && intent?.component?.className == "$PREFIX.MiuiFastConnectService") {
                preview.serviceConnection = chain.args[1] as ServiceConnection
                false
            } else {
                chain.proceed()
            }
        }
        module.hook(unbind).intercept { chain ->
            val connection = previews[chain.thisObject as? Activity]?.serviceConnection
            if (connection != null && connection === chain.args[0]) null else chain.proceed()
        }
        val updates = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    ?: return
                val battery = NativePopupBattery.read(intent) ?: return
                if (SystemClock.elapsedRealtime() > intent.getLongExtra(EXTRA_PREVIEW_DEADLINE, -1) ||
                    !runCatching { isNativePopupDeviceConnected(device) }.getOrDefault(false)
                ) return
                for ((activity, popup) in connectionPopups) {
                    if (activity.isFinishing || activity.intent.getStringExtra(EXTRA_ADDRESS) != device.address) continue
                    runCatching {
                        val info = airPodsInfo.get(popup.controller) ?: return@runCatching
                        val previous = popup.connectedState
                        if (previous != null && previous.battery.levels.contentEquals(battery.levels) &&
                            previous.battery.charging.contentEquals(battery.charging)
                        ) return@runCatching
                        setConnectState.invoke(info, BluetoothProfile.STATE_CONNECTED)
                        connectedDialog.invoke(popup.controller, 0)
                        popup.connectedState = Preview(device, battery)
                    }.onFailure { Log.w(TAG, "Could not update the open AirPods connection popup", it) }
                }
            }
        }
        dynamicResources = dynamic
        runCatching {
            context.registerReceiver(updates, IntentFilter(ACTION_CONNECTED_STATE), Context.RECEIVER_NOT_EXPORTED)
        }.onFailure { Log.w(TAG, "Could not register AirPods popup state updates", it) }
        return dynamic
    }

    companion object {
        private const val PREFIX = "com.android.bluetooth.ble.app.fastconnect"
        private const val ACTIVITY = "$PREFIX.MiuiFastConnectActivity"
        private const val TAG = "ApplePodsNativePopup"
        private const val EXTRA_ADDRESS = "headset_addresses"
        private const val EXTRA_PREVIEW_DEADLINE = BuildConfig.APPLICATION_ID + ".extra.POPUP_PREVIEW_DEADLINE"
        private const val ACTION_CONNECTED_STATE = BuildConfig.APPLICATION_ID + ".action.UPDATE_NATIVE_AIRPODS_POPUP"
        const val ACTION_REQUEST_CONNECTED_STATE = BuildConfig.APPLICATION_ID + ".action.REQUEST_NATIVE_AIRPODS_POPUP_STATE"

        fun requestedAddress(intent: Intent): String? = intent.getStringExtra(EXTRA_ADDRESS)

        fun isStockLaunch(intent: Intent): Boolean =
            intent.action == XiaomiFixModule.FAST_CONNECT_AIRPODS &&
                intent.component?.packageName == NATIVE_POPUP_HOST_PACKAGE &&
                intent.component?.className == ACTIVITY && !intent.hasExtra(EXTRA_PREVIEW_DEADLINE)

        fun updateOpenPopup(context: Context, device: BluetoothDevice, battery: NativePopupBattery) {
            val update = Intent(ACTION_CONNECTED_STATE).setPackage(NATIVE_POPUP_HOST_PACKAGE)
                .putExtra(EXTRA_PREVIEW_DEADLINE, SystemClock.elapsedRealtime() + 5_000)
                .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            context.sendBroadcast(battery.putIn(update))
        }

        @SuppressLint("MissingPermission")
        fun launch(context: Context, device: BluetoothDevice, battery: NativePopupBattery): Boolean {
            if (Build.VERSION.SDK_INT < 35) return false
            val request = Intent(XiaomiFixModule.FAST_CONNECT_AIRPODS)
                .setClassName(NATIVE_POPUP_HOST_PACKAGE, ACTIVITY)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                .putExtra(EXTRA_PREVIEW_DEADLINE, SystemClock.elapsedRealtime() + 5_000)
                .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
                .putExtra(EXTRA_ADDRESS, device.address)
                .putExtra("device_name_over_write", device.alias ?: device.name.orEmpty())
                .putExtra("headset_extra_data", intArrayOf(0, 3, 1, 16, 0, 0))
            val options = ActivityOptions.makeBasic().setShareIdentityEnabled(true)
            context.startActivity(battery.putIn(request), options.toBundle())
            return true
        }
    }
}
