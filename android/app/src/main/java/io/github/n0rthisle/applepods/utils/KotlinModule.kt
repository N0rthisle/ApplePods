package io.github.n0rthisle.applepods.utils

import android.annotation.SuppressLint
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.ImageView
import androidx.core.net.toUri
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam
import io.github.n0rthisle.applepods.milink.MiLinkAirPodsHook

private const val TAG = "ApplePodsHook"

@SuppressLint("DiscouragedApi", "PrivateApi")
class KotlinModule: XposedModule() {
    private fun logDiagnostic(priority: Int, message: String) {
        Log.println(priority, TAG, message)
        log(priority, TAG, message)
    }

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        logDiagnostic(Log.INFO, "module initialized at :: ${param.processName}")
        logDiagnostic(Log.INFO, "framework: $frameworkName($frameworkVersionCode) API $apiVersion")
    }

    @SuppressLint("UnsafeDynamicallyLoadedCode")
    override fun onPackageLoaded(param: PackageLoadedParam) {
        logDiagnostic(Log.INFO, "onPackageLoaded :: ${param.packageName}")

        if (param.packageName == "com.milink.service") {
            MiLinkAirPodsHook.install(this, param)
        }

        if (param.packageName == "com.google.android.bluetooth" || param.packageName == "com.android.bluetooth") {
            logDiagnostic(Log.INFO, "Bluetooth app detected, hooking l2c_fcr_chk_chan_modes")
            try {
                if (param.isFirstPackage) {
                    AirPodsHfpHook.install(this, param.defaultClassLoader)

                    val abi = android.os.Build.SUPPORTED_ABIS.first()
                    val soName = "libl2c_fcr_hook.so"

                    val candidates = buildList {
                        add("${moduleApplicationInfo.sourceDir}!/lib/$abi/$soName")

                        moduleApplicationInfo.splitSourceDirs?.forEach { split ->
                            add("$split!/lib/$abi/$soName")
                        }
                    }

                    var loaded = false

                    for (path in candidates) {
                        try {
                            logDiagnostic(Log.INFO, "Trying to load native lib from $path")
                            System.load(path)
                            logDiagnostic(Log.INFO, "Loaded native lib from $path")
                            loaded = true
                            break
                        } catch (e: Throwable) {
                            logDiagnostic(Log.WARN, "Failed to load from $path: ${e.message}")
                        }
                    }

                    if (!loaded) {
                        logDiagnostic(Log.ERROR, "Could not load $soName from base or splits")
                        return
                    }

                    val remotePrefValue = getRemotePreferences("io.github.n0rthisle.applepods").getBoolean("vendor_id_hook", false)
                    logDiagnostic(Log.INFO, "sdp hook enabled (remote pref): $remotePrefValue")
                    NativeBridge.setSdpHook(remotePrefValue)
                    logDiagnostic(Log.INFO, "Native library loaded successfully")
                }
            } catch (e: Exception) {
                logDiagnostic(Log.ERROR, "Failed to load native library: ${e.message}")
            }
        }

        if (param.packageName == "com.google.android.settings") {
            hookSettingsController(param, "com.google.android.settings.bluetooth.AdvancedBluetoothDetailsHeaderController")
        }

        if (param.packageName == "com.android.settings") {
            hookSettingsController(param, "com.android.settings.bluetooth.AdvancedBluetoothDetailsHeaderController")
        }
    }

    private fun hookSettingsController(param: PackageLoadedParam, className: String) {
        logDiagnostic(Log.INFO, "Settings app detected, hooking Bluetooth icon handling")
        try {
            val headerControllerClass = Class.forName(className, false, param.defaultClassLoader)
            val updateIconMethod = headerControllerClass.getDeclaredMethod(
                "updateIcon",
                ImageView::class.java,
                String::class.java
            )

            hook(updateIconMethod).intercept { chain ->
                try {
                    logDiagnostic(Log.INFO, "Bluetooth icon hook called with args: ${chain.args.joinToString(", ")}")
                    val imageView = chain.args[0] as? ImageView
                    val iconUri = chain.args[1] as? String

                    if (imageView == null || iconUri == null) {
                        return@intercept chain.proceed()
                    }

                    val uri = iconUri.toUri()
                    if (!uri.toString().startsWith("android.resource://io.github.n0rthisle.applepods")) {
                        return@intercept chain.proceed()
                    }

                    logDiagnostic(Log.INFO, "Handling AirPods icon URI: $uri")

                    Handler(Looper.getMainLooper()).post {
                        try {
                            val context = imageView.context
                            val packageName = uri.authority ?: return@post
                            val packageContext = context.createPackageContext(
                                packageName,
                                Context.CONTEXT_IGNORE_SECURITY
                            )

                            val resPath = uri.pathSegments
                            if (resPath.size >= 2 && resPath[0] == "drawable") {
                                val resourceName = resPath[1]
                                val resourceId = packageContext.resources.getIdentifier(
                                    resourceName, "drawable", packageName
                                )

                                if (resourceId != 0) {
                                    val drawable = packageContext.resources.getDrawable(
                                        resourceId, packageContext.theme
                                    )
                                    imageView.setImageDrawable(drawable)
                                    imageView.alpha = 1.0f
                                    logDiagnostic(Log.INFO, "Successfully loaded icon from resource: $resourceName")
                                } else {
                                    logDiagnostic(Log.ERROR, "Resource not found: $resourceName")
                                }
                            }
                        } catch (e: Exception) {
                            logDiagnostic(Log.ERROR, "Error loading resource from URI $uri: ${e.message}")
                        }
                    }
                    null
                } catch (e: Exception) {
                    logDiagnostic(Log.ERROR, "Error in Bluetooth icon hook: ${e.message}")
                    chain.proceed()
                }
            }

            logDiagnostic(Log.INFO, "Successfully hooked updateIcon method in Bluetooth settings")
        } catch (e: Exception) {
            logDiagnostic(Log.ERROR, "Failed to hook Bluetooth icon handler: ${e.message}")
        }
    }
}

object NativeBridge {
    external fun setSdpHook(enabled: Boolean)
}
