package io.github.n0rthisle.applepods.presentation.screens.onboarding

import android.Manifest.permission.*
import android.app.AppOpsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.BluetoothHeadphones
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val bluetooth = arrayOf(BLUETOOTH_CONNECT, BLUETOOTH_SCAN, BLUETOOTH_ADVERTISE)
private val phone = arrayOf(READ_PHONE_STATE, ANSWER_PHONE_CALLS)
private val isXiaomi = Build.MANUFACTURER.equals("Xiaomi", true) ||
    Build.BRAND.lowercase() in setOf("xiaomi", "redmi", "poco")

private data class Permissions(
    val bluetoothGranted: Boolean,
    val phoneGranted: Boolean,
    val unrestricted: Boolean?,
    val autostart: Boolean?,
)

private fun Context.granted(permissions: Array<String>) =
    permissions.all { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

private fun Context.readPermissions() = Permissions(
    bluetoothGranted = granted(bluetooth),
    phoneGranted = granted(phone),
    unrestricted = runCatching {
        if (isXiaomi) {
            // HyperOS background restrictions are independent of Android's Doze allowlist.
            Settings.System.getString(contentResolver, "MILLET_NO_RESTRICT_APP")
                ?.split(',')?.any { it.trim() == packageName }
        } else {
            getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName)
        }
    }.getOrNull(),
    autostart = if (isXiaomi) readAutostart() else null,
)

private fun Context.readAutostart(): Boolean? = runCatching {
    val ops = getSystemService(AppOpsManager::class.java)
    val check = AppOpsManager::class.java.getMethod(
        "checkOpNoThrow", Integer.TYPE, Integer.TYPE, String::class.java,
    )
    // Xiaomi OP_AUTO_START. A default or inaccessible mode tells us nothing about the switch.
    when (check.invoke(ops, 10008, applicationInfo.uid, packageName)) {
        AppOpsManager.MODE_ALLOWED -> true
        AppOpsManager.MODE_IGNORED, AppOpsManager.MODE_ERRORED -> false
        else -> null
    }
}.getOrNull()

private fun Context.openSettings(vararg destinations: Intent) {
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
    for (intent in listOf(*destinations, details)) {
        if (runCatching { startActivity(intent) }.isSuccess) return
    }
    Toast.makeText(this, "请在系统设置中打开 ApplePods 的应用详情。", Toast.LENGTH_LONG).show()
}

private fun Context.openBatterySettings() {
    if (isXiaomi) {
        openSettings(
            Intent("miui.intent.action.HIDDEN_APPS_CONFIG_ACTIVITY").setPackage("com.miui.powerkeeper")
                .putExtra("package_name", packageName).putExtra("package_label", "ApplePods"),
            Intent().setClassName("com.miui.powerkeeper", "com.miui.powerkeeper.ui.HiddenAppsConfigActivity")
                .putExtra("package_name", packageName).putExtra("package_label", "ApplePods"),
        )
    } else {
        openSettings(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
    }
}

@Composable
internal fun PermissionsPage(motion: GuideMotion, onForward: () -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var revision by remember { mutableIntStateOf(0) }
    var permissions by remember {
        mutableStateOf(
            Permissions(
                bluetoothGranted = context.granted(bluetooth),
                phoneGranted = context.granted(phone),
                unrestricted = null,
                autostart = null,
            ),
        )
    }
    var askedBluetooth by rememberSaveable { mutableStateOf(false) }
    var askedPhone by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        revision++
    }
    fun request(group: Array<String>, asked: Boolean) {
        val missing = group.filter { context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (asked && missing.none { activity?.shouldShowRequestPermissionRationale(it) == true }) {
            context.openSettings()
        } else {
            launcher.launch(missing.toTypedArray())
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { revision++ }
    LaunchedEffect(revision) {
        permissions = withContext(Dispatchers.IO) { context.readPermissions() }
    }
    val state = permissions
    GuidePage(
        motion = motion,
        heading = { GuideTitle(MiuixIcons.Symbol.BluetoothHeadphones.toImageVector(), "基础权限") },
        onContinue = { if (context.granted(bluetooth)) onForward() else revision++ },
        enabled = state.bluetoothGranted,
        onRefresh = { revision++ },
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 6.dp)) {
                PermissionRow("蓝牙", state.bluetoothGranted, "去授权") {
                    request(bluetooth, askedBluetooth)
                    askedBluetooth = true
                }
                PermissionRow("电话", state.phoneGranted, "去授权") {
                    request(phone, askedPhone)
                    askedPhone = true
                }
                PermissionRow(
                    "电池无限制", state.unrestricted,
                    if (state.unrestricted == null) "手动确认" else "去设置",
                ) { context.openBatterySettings() }
                PermissionRow(
                    "自启动", state.autostart,
                    if (state.autostart == null) "手动确认" else "去设置",
                ) {
                    context.openSettings(
                        Intent().setClassName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
                        Intent("miui.intent.action.OP_AUTO_START").setPackage("com.miui.securitycenter"),
                    )
                }
            }
        }
    }
}

@Composable
internal fun PermissionRow(
    title: String,
    granted: Boolean?,
    action: String,
    description: String? = null,
    onClick: (() -> Unit)?,
) {
    val request = onClick.takeUnless { granted == true }
    BasicComponent(
        modifier = Modifier.heightIn(min = 56.dp),
        title = title,
        summary = description,
        onClick = request,
        endActions = {
            if (granted == true) {
                Icon(
                    Icons.Default.Check, "已开启",
                    Modifier.size(21.dp).background(Color(0xFF35C759), CircleShape).padding(3.dp),
                    tint = Color.White,
                )
            } else {
                val tint = MiuixTheme.colorScheme.onSurface
                Text(action, style = MiuixTheme.textStyles.body2, color = tint)
                if (request != null) {
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(18.dp), tint = tint)
                }
            }
        },
    )
}
