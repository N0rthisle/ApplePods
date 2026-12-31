package io.github.n0rthisle.applepods.xiaomifix

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.Application
import android.app.KeyguardManager
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.widget.Toast
import io.github.n0rthisle.applepods.BuildConfig
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.BatteryComponent
import io.github.n0rthisle.applepods.data.BatteryStatus
import io.github.n0rthisle.applepods.notifications.ConnectionIsland
import io.github.n0rthisle.applepods.services.ServiceManager
import org.json.JSONObject

internal const val NATIVE_POPUP_HOST_PACKAGE = "com.xiaomi.bluetooth"
private const val ACTION_PREVIEW = BuildConfig.APPLICATION_ID + ".action.PREVIEW_NATIVE_AIRPODS_POPUP"
internal const val PERMISSION_PREVIEW = BuildConfig.APPLICATION_ID + ".permission.NATIVE_POPUP_PREVIEW"
private const val EXTRA_SURFACE = "surface"
private const val EXTRA_ISLAND = "allow_island"
private const val EXTRA_BOTTOM = "allow_bottom"
private const val EXTRA_LEVELS = "levels"
private const val EXTRA_CHARGING = "charging"
private const val TAG = "ApplePodsNativePopup"
private const val CONNECTION_POPUP_WINDOW_MS = 12_000L

private enum class PreviewResult {
    NO_RESPONSE,
    SUBMITTED,
    NOT_CONNECTED,
    NO_BATTERY,
    UNAVAILABLE,
    SKIPPED,
}

internal class NativePopupBattery private constructor(val levels: IntArray, val charging: BooleanArray) {
    fun levelText(index: Int): String = levels[index].takeIf { it >= 0 }?.toString() ?: "-"

    fun putIn(intent: Intent): Intent = intent.putExtra(EXTRA_LEVELS, levels)
        .putExtra(EXTRA_CHARGING, charging)

    companion object {
        fun read(intent: Intent): NativePopupBattery? {
            val levels = intent.getIntArrayExtra(EXTRA_LEVELS) ?: return null
            val charging = intent.getBooleanArrayExtra(EXTRA_CHARGING) ?: return null
            if (levels.size != 3 || charging.size != 3 || levels.any { it !in -1..100 } ||
                levels.all { it == -1 }
            ) return null
            return NativePopupBattery(levels, charging)
        }
    }
}

@SuppressLint("MissingPermission", "PrivateApi")
internal fun isNativePopupDeviceConnected(device: BluetoothDevice): Boolean =
    device.bondState == BluetoothDevice.BOND_BONDED &&
        BluetoothDevice::class.java.getMethod("isConnected").invoke(device) == true

internal object NativePopupPreview {
    enum class Surface { ISLAND, BOTTOM, AUTOMATIC, UPDATE }

    fun request(
        context: Context, surface: Surface, island: Boolean = true, bottom: Boolean = true,
    ): Boolean {
        val silent = surface == Surface.AUTOMATIC || surface == Surface.UPDATE
        fun fail(result: PreviewResult): Boolean {
            if (!silent) report(context, result)
            return false
        }

        val service = ServiceManager.getService() ?: return fail(PreviewResult.NOT_CONNECTED)
        val connection = service.aacpConnectionState.value
        val device = service.device
        if (!connection.connected || device == null || connection.deviceAddress != device.address) {
            return fail(PreviewResult.NOT_CONNECTED)
        }

        val systemHost = runCatching { context.packageManager.getApplicationInfo(NATIVE_POPUP_HOST_PACKAGE, 0) }
            .getOrNull()
        if (systemHost == null || systemHost.flags and ApplicationInfo.FLAG_SYSTEM == 0) {
            return fail(PreviewResult.UNAVAILABLE)
        }

        val batteries = service.getBatteryForCurrentSession().associateBy { it.component }
        if (service.aacpConnectionState.value != connection) {
            return fail(PreviewResult.NOT_CONNECTED)
        }
        // The Xiaomi host requires three slots. Supply the headset once and leave the rest unknown.
        val primary = if (BatteryComponent.HEADPHONES in batteries) BatteryComponent.HEADPHONES else BatteryComponent.LEFT
        val components = listOf(primary, BatteryComponent.RIGHT, BatteryComponent.CASE)
        val levels = components.map { component ->
            batteries[component]?.takeIf {
                it.status != BatteryStatus.DISCONNECTED && it.level in 0..100
            }?.level ?: -1
        }.toIntArray()
        if (levels.all { it == -1 }) return fail(PreviewResult.NO_BATTERY)
        val charging = components.map { component ->
            val status = batteries[component]?.status
            status == BatteryStatus.CHARGING || status == BatteryStatus.OPTIMIZED_CHARGING
        }.toBooleanArray()
        val intent = Intent(ACTION_PREVIEW).setPackage(NATIVE_POPUP_HOST_PACKAGE)
            .putExtra(EXTRA_SURFACE, surface.name)
            .putExtra(EXTRA_ISLAND, island)
            .putExtra(EXTRA_BOTTOM, bottom)
            .putExtra(BluetoothDevice.EXTRA_DEVICE, device)
            .putExtra(EXTRA_LEVELS, levels)
            .putExtra(EXTRA_CHARGING, charging)
        val reply = if (silent) null else object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                report(context, PreviewResult.entries.getOrElse(resultCode) { PreviewResult.NO_RESPONSE })
            }
        }
        return runCatching {
            context.applicationContext.sendOrderedBroadcast(
                intent, null, reply, null, PreviewResult.NO_RESPONSE.ordinal, null, null,
            )
            true
        }.getOrElse { fail(PreviewResult.UNAVAILABLE) }
    }

    private fun report(context: Context, result: PreviewResult) {
        val message = when (result) {
            PreviewResult.NO_RESPONSE -> R.string.native_popup_preview_reload
            PreviewResult.SUBMITTED -> R.string.native_popup_preview_submitted
            PreviewResult.NOT_CONNECTED -> R.string.native_popup_preview_connect
            PreviewResult.NO_BATTERY -> R.string.native_popup_preview_wait_battery
            PreviewResult.UNAVAILABLE -> R.string.native_popup_preview_unavailable
            PreviewResult.SKIPPED -> return
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
}

internal class NativePopupPreviewHost(private val module: XiaomiFixModule, private val loader: ClassLoader) {
    private data class ConnectionBattery(val device: BluetoothDevice, val battery: NativePopupBattery, val at: Long)
    private data class BottomLaunch(val address: String, val fromApp: Boolean, val at: Long)

    private class IslandPreview(val address: String, val state: Array<String>, val notification: Any) {
        var params: Any? = null
    }

    private val pendingIsland = ThreadLocal<IslandPreview>()
    private val readNativeState by lazy {
        hostClass("com.android.bluetooth.ble.app.offlinefind.OfflineFindProvider")
            .getMethod("getAirPodsState", String::class.java, Context::class.java)
    }
    @Volatile private var recentBottomLaunch: BottomLaunch? = null
    private var recentBattery: ConnectionBattery? = null
    private var registered = false
    private var islandHookInstalled = false

    fun install(context: Context?) {
        if (context?.packageName == NATIVE_POPUP_HOST_PACKAGE) {
            register(context)
            return
        }
        runCatching {
            val onCreate = hostClass("com.android.bluetooth.ble.MiuiApplication").getDeclaredMethod("onCreate")
            module.hook(onCreate).intercept { chain ->
                val result = chain.proceed()
                (chain.thisObject as? Application)?.let(::register)
                result
            }
        }.onFailure { Log.w(TAG, "Could not attach native popup preview", it) }
    }

    private fun register(context: Context) {
        if (registered) return
        runCatching {
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (!isOrderedBroadcast || intent.action != ACTION_PREVIEW) return
                    resultCode = runCatching { preview(context, intent) }.getOrElse {
                        Log.w(TAG, "Could not submit native popup preview", it)
                        PreviewResult.UNAVAILABLE
                    }.ordinal
                }
            }, IntentFilter(ACTION_PREVIEW), PERMISSION_PREVIEW, null, Context.RECEIVER_EXPORTED)
            registered = true
        }.onFailure { Log.w(TAG, "Could not register native popup preview", it) }
        if (registered) {
            runCatching { ConnectionNotificationHost(context).register() }
                .onFailure { Log.w(TAG, "Cannot register connection notification host", it) }
            observeBottomLaunches()
            // Xiaomi can also initiate an AirPods island without a request from the app.
            runCatching {
                val show = hostClass("com.android.bluetooth.ble.app.MiuiBluetoothNotification").getMethod(
                    "showConnectToastForAirPods", Int::class.javaPrimitiveType, BluetoothDevice::class.java,
                    Int::class.javaPrimitiveType,
                )
                val prefs = module.getRemotePreferences(BuildConfig.APPLICATION_ID)
                module.hook(show).intercept { chain ->
                    if (pendingIsland.get() == null && chain.args[0] == BluetoothProfile.STATE_CONNECTED &&
                        !ConnectionIsland.enabled(prefs)
                    ) null else chain.proceed()
                }
            }.onFailure { Log.w(TAG, "Cannot select native AirPods island", it) }
            registerOpenPopupRequests(context)
        }
    }

    @SuppressLint("MissingPermission")
    private fun observeBottomLaunches() {
        runCatching {
            val start = ContextWrapper::class.java.getMethod("startActivity", Intent::class.java)
            module.hook(start).intercept { chain ->
                val context = chain.thisObject as? Context
                val intent = chain.args[0] as? Intent
                if (context != null && intent != null && NativeBottomPopupPreview.isStockLaunch(intent)) {
                    runCatching {
                        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                        val top = topPackage(context)
                        if (device != null && top != NATIVE_POPUP_HOST_PACKAGE) {
                            val fromApp = top != null && top != "com.android.settings" && !onHomeScreen(context)
                            recentBottomLaunch = BottomLaunch(device.address, fromApp, SystemClock.elapsedRealtime())
                        }
                    }.onFailure { Log.d(TAG, "Could not read the scene before the AirPods popup", it) }
                }
                chain.proceed()
            }
        }.onFailure { Log.w(TAG, "Could not observe the native bottom popup", it) }
    }

    @SuppressLint("MissingPermission")
    private fun registerOpenPopupRequests(context: Context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val snapshot = recentBattery ?: return
                if (intent.action == BluetoothDevice.ACTION_ACL_DISCONNECTED) {
                    val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    val transport = intent.getIntExtra(BluetoothDevice.EXTRA_TRANSPORT, BluetoothDevice.TRANSPORT_AUTO)
                    if (device == snapshot.device && transport != BluetoothDevice.TRANSPORT_LE) recentBattery = null
                    return
                }
                if (snapshot.device.address != NativeBottomPopupPreview.requestedAddress(intent) ||
                    SystemClock.elapsedRealtime() - snapshot.at > CONNECTION_POPUP_WINDOW_MS
                ) return
                if (runCatching { isNativePopupDeviceConnected(snapshot.device) }.getOrDefault(false)) {
                    NativeBottomPopupPreview.updateOpenPopup(context, snapshot.device, snapshot.battery)
                }
            }
        }
        val filter = IntentFilter(NativeBottomPopupPreview.ACTION_REQUEST_CONNECTED_STATE).apply {
            addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
        }
        runCatching { context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED) }
            .onFailure { Log.w(TAG, "Could not register native popup battery requests", it) }
    }

    @SuppressLint("MissingPermission")
    private fun preview(context: Context, intent: Intent): PreviewResult {
        val device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
            ?: return PreviewResult.NOT_CONNECTED
        if (!isNativePopupDeviceConnected(device)) {
            return PreviewResult.NOT_CONNECTED
        }
        val battery = NativePopupBattery.read(intent) ?: return PreviewResult.NO_BATTERY
        val surface = intent.getStringExtra(EXTRA_SURFACE)
        return when (surface) {
            NativePopupPreview.Surface.ISLAND.name -> showIsland(context, device, battery)
            NativePopupPreview.Surface.BOTTOM.name -> showBottom(context, device, battery)
            NativePopupPreview.Surface.AUTOMATIC.name, NativePopupPreview.Surface.UPDATE.name -> {
                val bottom = intent.getBooleanExtra(EXTRA_BOTTOM, true)
                val island = intent.getBooleanExtra(EXTRA_ISLAND, true)
                if (bottom) {
                    recentBattery = ConnectionBattery(device, battery, SystemClock.elapsedRealtime())
                    NativeBottomPopupPreview.updateOpenPopup(context, device, battery)
                }
                if (surface == NativePopupPreview.Surface.AUTOMATIC.name) {
                    showAutomatically(context, device, battery, island, bottom)
                } else {
                    PreviewResult.SUBMITTED
                }
            }
            else -> PreviewResult.UNAVAILABLE
        }
    }

    private fun showAutomatically(
        context: Context, device: BluetoothDevice, battery: NativePopupBattery, island: Boolean, bottom: Boolean,
    ): PreviewResult {
        if (context.getSystemService(PowerManager::class.java)?.isInteractive != true ||
            context.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked != false
        ) return PreviewResult.SKIPPED

        val nativeState = readNativeState.invoke(null, device.address, context) as? Array<*>
        if (nativeState?.getOrNull(9) == "true" &&
            listOf(1, 3).any { index ->
                (nativeState.getOrNull(index) as? String)?.toIntOrNull()?.let { it in 0..100 } == true
            }
        ) return PreviewResult.SKIPPED

        if (homeChecker(context).getMethod("isBluetoothPairingDialogShowing", Context::class.java, BluetoothDevice::class.java)
                .invoke(null, context, device) == true
        ) return PreviewResult.SKIPPED

        if (topPackage(context) == NATIVE_POPUP_HOST_PACKAGE) {
            val launch = recentBottomLaunch
            if (island && launch != null && launch.address == device.address && launch.fromApp &&
                SystemClock.elapsedRealtime() - launch.at <= CONNECTION_POPUP_WINDOW_MS
            ) return showIsland(context, device, battery)
            return PreviewResult.SUBMITTED
        }
        return when {
            bottom && onHomeScreen(context) -> showBottom(context, device, battery)
            island -> showIsland(context, device, battery)
            else -> PreviewResult.SKIPPED
        }
    }

    private fun homeChecker(context: Context): Class<*> = Class.forName(
        "com.android.bluetooth.ble.app.fastconnect.airpods.HomeScreenChecker", false, context.classLoader,
    )

    private fun onHomeScreen(context: Context): Boolean =
        homeChecker(context).getMethod("isOnHomeOrCoverScreen", Context::class.java).invoke(null, context) == true

    @Suppress("DEPRECATION")
    private fun topPackage(context: Context): String? {
        val task = runCatching { context.getSystemService(ActivityManager::class.java)?.getRunningTasks(1)?.firstOrNull() }
            .getOrNull()
        return task?.topActivity?.packageName ?: homeChecker(context)
            .getDeclaredMethod("getTopPackageName", Context::class.java)
            .apply { isAccessible = true }.invoke(null, context) as? String
    }

    private fun showBottom(context: Context, device: BluetoothDevice, battery: NativePopupBattery): PreviewResult =
        if (NativeBottomPopupPreview.launch(context, device, battery)) PreviewResult.SUBMITTED else PreviewResult.UNAVAILABLE

    @SuppressLint("PrivateApi")
    private fun showIsland(context: Context, device: BluetoothDevice, battery: NativePopupBattery): PreviewResult {
        if (battery.levels[0] == -1 && battery.levels[1] == -1) {
            return PreviewResult.NO_BATTERY
        }

        val notification = hostClass("com.android.bluetooth.ble.app.MiuiBluetoothNotification")
        val instance = notification.getField("mMiuiBluetoothNotification").get(null)
            ?: return PreviewResult.UNAVAILABLE
        val isMainUser = notification.getDeclaredMethod("isMainUser").apply { isAccessible = true }
        if (isMainUser.invoke(instance) != true) return PreviewResult.UNAVAILABLE

        val show = notification.getMethod(
            "showConnectToastForAirPods", Int::class.javaPrimitiveType, BluetoothDevice::class.java,
            Int::class.javaPrimitiveType,
        )
        installIslandHooks(notification)

        // The notification reads these fields synchronously on the requesting thread.
        val state = arrayOf(
            "false", battery.levelText(0), "false", battery.levelText(1), battery.levelText(2),
            battery.charging[0].toString(), battery.charging[1].toString(),
            battery.charging[2].toString(), "", "true",
        )
        val preview = IslandPreview(device.address, state, instance)
        pendingIsland.set(preview)
        try {
            show.invoke(instance, BluetoothProfile.STATE_CONNECTED, device, 0)
        } finally {
            pendingIsland.remove()
        }
        val params = preview.params ?: return PreviewResult.UNAVAILABLE
        val payload = JSONObject(params.toString())
        for (side in listOf("left", "right")) {
            val icon = payload.getJSONObject(side).getJSONObject("iconParams")
            icon.put("category", "raw")
        }
        val request = Bundle().apply {
            putString("notifyId", "headset_wear_notification")
            putString("strong_toast_category", "video_text_text_video")
            putParcelable("target", null)
            putLong("duration", 5_000L)
            putString("status_bar_strong_toast", "show_custom_strong_toast")
            putString("package_name", NATIVE_POPUP_HOST_PACKAGE)
            putString("island_param", payload.toString())
        }
        val statusBar = context.getSystemService("statusbar") ?: return PreviewResult.UNAVAILABLE
        statusBar.javaClass.getMethod("setStatus", Int::class.javaPrimitiveType, String::class.java, Bundle::class.java)
            .invoke(statusBar, 1, "strong_toast_action", request)
        return PreviewResult.SUBMITTED
    }

    private fun installIslandHooks(notification: Class<*>) {
        if (islandHookInstalled) return
        check(readNativeState.returnType == Array<String>::class.java)
        val prepareParams = notification.declaredMethods.single {
            it.name == "getParamsForAirPods" && it.returnType.name == "com.android.bluetooth.ble.app.MiuiHeadsetIslandParam"
        }
        module.hook(readNativeState).intercept { chain ->
            val preview = pendingIsland.get()
            if (preview != null && chain.args[0] == preview.address) preview.state else chain.proceed()
        }
        module.hook(prepareParams).intercept { chain ->
            val params = chain.proceed()
            val preview = pendingIsland.get()
            if (preview != null && chain.thisObject === preview.notification) {
                // The preview submits the Xiaomi payload in this request so dispatch failures reach the caller.
                preview.params = params
                null
            } else {
                params
            }
        }
        islandHookInstalled = true
    }

    private fun hostClass(name: String): Class<*> = Class.forName(name, false, loader)
}
