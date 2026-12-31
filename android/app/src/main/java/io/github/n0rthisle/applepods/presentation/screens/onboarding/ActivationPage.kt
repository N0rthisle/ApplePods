package io.github.n0rthisle.applepods.presentation.screens.onboarding

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.libxposed.service.XposedService
import io.github.n0rthisle.applepods.utils.RootAccess
import io.github.n0rthisle.applepods.utils.RootAccessState
import io.github.n0rthisle.applepods.utils.XposedServiceHolder
import io.github.n0rthisle.applepods.utils.supportsRootlessBluetooth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonDefaults
import top.yukonga.miuix.kmp.glass.GlassPopupAnchor
import top.yukonga.miuix.kmp.glass.GlassPopupSizing
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Key
import top.yukonga.miuix.kmp.symbol.toImageVector
import top.yukonga.miuix.kmp.theme.LocalContentColor
import top.yukonga.miuix.kmp.theme.MiuixTheme

private val bluetoothPackages = listOf("com.android.bluetooth", "com.google.android.bluetooth")

@Composable
internal fun ActivationPage(
    motion: GuideMotion,
    skipAnchor: GlassPopupAnchor,
    onSkip: () -> Unit,
    onForward: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val root by RootAccessState.status.collectAsState()
    val checkingRoot by RootAccessState.checkingManually.collectAsState()
    val service by XposedServiceHolder.serviceState.collectAsState()
    var revision by remember { mutableIntStateOf(0) }
    var bluetoothScope by remember(service) { mutableStateOf<Boolean?>(null) }
    val rootGranted = root == RootAccess.GRANTED
    val supported = remember { supportsRootlessBluetooth() }
    var showCheckingRoot by remember { mutableStateOf(checkingRoot) }

    LaunchedEffect(checkingRoot) {
        if (checkingRoot) {
            delay(150)
            showCheckingRoot = true
        } else {
            showCheckingRoot = false
        }
    }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        revision++
        scope.launch { RootAccessState.check(automatic = true) }
    }
    LaunchedEffect(service, revision) {
        val bound = service ?: return@LaunchedEffect
        bluetoothScope = withContext(Dispatchers.IO) {
            runCatching { bound.scope.any { it in bluetoothPackages } }.getOrNull()
        }
    }
    fun recheck() {
        revision++
        scope.launch { RootAccessState.check() }
    }
    val rootSummary = when {
        showCheckingRoot -> "正在检测 Root 权限…"
        root == RootAccess.GRANTED -> "已授权，可在应用内重启作用域"
        root == RootAccess.TIMED_OUT -> "授权超时，请检查 Root 管理器"
        root == RootAccess.FAILED -> "检测失败，请检查 Root 管理器"
        root == RootAccess.DENIED -> "未获授权，请检查 Root 管理器"
        else -> "用于重启作用域和获取系统诊断日志"
    }
    GuidePage(
        motion = motion,
        heading = { GuideTitle(MiuixIcons.Symbol.Key.toImageVector(), "Root 与 LSPosed") },
        onContinue = { if (!checkingRoot) (if (rootGranted) onForward else onSkip)() },
        skipAnchor = skipAnchor.takeUnless { rootGranted },
        label = if (rootGranted) "继续" else "跳过",
        onRefresh = ::recheck,
        checking = showCheckingRoot,
    ) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(vertical = 6.dp)) {
                PermissionRow(
                    "Root 权限", rootGranted && !showCheckingRoot,
                    if (showCheckingRoot) "检测中" else "去授权",
                    description = rootSummary,
                    onClick = if (showCheckingRoot) null else {
                        { if (!checkingRoot) recheck() }
                    },
                )
                val bound = service
                val summary = when {
                    bound == null -> "请启用 ApplePods 并勾选蓝牙作用域"
                    bluetoothScope == true -> "模块已激活，蓝牙作用域已开启"
                    bluetoothScope == false -> "模块已激活，请添加蓝牙作用域"
                    else -> "模块已激活，蓝牙作用域待确认"
                }
                PermissionRow(
                    "LSPosed 模块", bluetoothScope,
                    if (bound != null && bluetoothScope == false) "去授权" else "去设置",
                    description = summary,
                ) {
                    if (bound != null && bluetoothScope == false) {
                        context.requestBluetoothScope(bound) { scope.launch { revision++ } }
                    } else {
                        context.openLSPosed()
                    }
                }
            }
        }
        if (!supported && bluetoothScope != true) {
            GuideSummary("当前系统可能需要蓝牙作用域才能使用完整的耳机控制功能。")
        }
    }
}

// Align the popup's end edge with the end of the centered action row.
internal val SkipPopupWidth = 288.dp

private val SkipPopupCornerRadius = 32.dp
private val SkipActionInset = 12.dp
// Concentric with the outer popup radius: 32 - 12 = 20 dp.
private val SkipActionCornerRadius = SkipPopupCornerRadius - SkipActionInset

@Composable
internal fun BoxScope.SkipRootPopup(
    show: Boolean,
    anchor: GlassPopupAnchor,
    backdrop: Backdrop?,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val stacked = LocalDensity.current.fontScale >= 1.45f
    GlassTransformPopup(
        show = show,
        onDismissRequest = onDismiss,
        anchor = anchor,
        backdrop = backdrop,
        anchorContent = {
            CompositionLocalProvider(LocalContentColor provides colors.onSurface) {
                Row(
                    Modifier.fillMaxSize(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) { GuideActionLabel("跳过") }
            }
        },
        sizing = GlassPopupSizing(minWidth = SkipPopupWidth, maxWidth = SkipPopupWidth),
        horizontalAlignment = Alignment.End,
        anchorAlpha = GuideGlassAlpha,
        maskColor = Color.Black.copy(alpha = if (dark) 0.36f else 0.15f),
        cornerRadius = SkipPopupCornerRadius,
        // Lift above the 48 dp bottom action row into the lower-center visual focus zone.
        gap = (-56).dp,
        contentPadding = PaddingValues(0.dp),
    ) {
        Column(
            Modifier.fillMaxWidth().padding(top = 24.dp, bottom = SkipActionInset),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "跳过 Root 授权？",
                    style = MiuixTheme.textStyles.title3.copy(fontWeight = FontWeight.SemiBold),
                    color = colors.onSurface,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    "空间音频等高级功能将暂不可用。你可随时在「关于」中重新授权。",
                    style = MiuixTheme.textStyles.body2.copy(
                        lineHeight = 20.sp,
                        lineBreak = LineBreak.Heading,
                    ),
                    color = colors.onSurfaceVariantSummary,
                    textAlign = TextAlign.Center,
                )
            }
            Spacer(Modifier.height(22.dp))
            SkipRootActions(
                dark = dark,
                stacked = stacked,
                onDismiss = onDismiss,
                onConfirm = onConfirm,
            )
        }
    }
}

@Composable
private fun SkipRootActions(
    dark: Boolean,
    stacked: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val secondaryFill = if (dark) Color.White.copy(alpha = 0.11f) else Color.Black.copy(alpha = 0.06f)
    val secondaryRim = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.18f else 0.60f),
            colors.onSurface.copy(alpha = if (dark) 0.03f else 0.06f),
        ),
    )
    val secondaryColors = GlassDialogButtonDefaults.buttonColors().copy(
        color = secondaryFill,
        contentColor = colors.onSurface,
    )
    val primaryColors = GlassDialogButtonDefaults.buttonColors().copy(
        color = colors.onSurface,
        contentColor = colors.surface,
    )
    val buttonShape = RoundedCornerShape(SkipActionCornerRadius)
    val secondaryButton: @Composable (Modifier) -> Unit = { modifier ->
        GlassDialogButton(
            onClick = onDismiss,
            modifier = modifier.border(0.6.dp, secondaryRim, buttonShape),
            cornerRadius = SkipActionCornerRadius,
            minHeight = 44.dp,
            colors = secondaryColors,
            pressedColor = colors.onSurface.copy(alpha = if (dark) 0.16f else 0.10f),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                "返回",
                style = MiuixTheme.textStyles.body1,
                color = LocalContentColor.current,
                maxLines = 1,
            )
        }
    }
    val primaryButton: @Composable (Modifier) -> Unit = { modifier ->
        GlassDialogButton(
            onClick = onConfirm,
            modifier = modifier,
            cornerRadius = SkipActionCornerRadius,
            minHeight = 44.dp,
            colors = primaryColors,
            pressedColor = colors.surface.copy(alpha = 0.18f),
            insideMargin = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
        ) {
            Text(
                "确认跳过",
                style = MiuixTheme.textStyles.body1.copy(fontWeight = FontWeight.Medium),
                color = LocalContentColor.current,
                maxLines = 1,
            )
        }
    }
    if (stacked) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = SkipActionInset),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            primaryButton(Modifier.fillMaxWidth())
            secondaryButton(Modifier.fillMaxWidth())
        }
    } else {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = SkipActionInset),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            secondaryButton(Modifier.weight(1f))
            primaryButton(Modifier.weight(1f))
        }
    }
}

private fun Context.openLSPosed() {
    val opened = runCatching {
        val intent = packageManager.getLaunchIntentForPackage("org.lsposed.manager") ?: return@runCatching false
        startActivity(intent)
        true
    }.getOrDefault(false)
    if (!opened) Toast.makeText(this, "请手动打开 LSPosed 管理器，在模块中启用 ApplePods。", Toast.LENGTH_LONG).show()
}

private fun Context.requestBluetoothScope(service: XposedService, refresh: () -> Unit) {
    val app = applicationContext
    fun failed() {
        app.mainExecutor.execute {
            Toast.makeText(app, "请在 LSPosed 中为 ApplePods 勾选蓝牙作用域。", Toast.LENGTH_LONG).show()
        }
    }
    val installed = bluetoothPackages.filter {
        runCatching { packageManager.getApplicationInfo(it, 0) }.isSuccess
    }
    if (installed.isEmpty()) return openLSPosed()
    runCatching {
        service.requestScope(installed, object : XposedService.OnScopeEventListener {
            override fun onScopeRequestApproved(scope: List<String>) = refresh()
            override fun onScopeRequestFailed(message: String) = failed()
        })
    }.onFailure { failed() }
}
