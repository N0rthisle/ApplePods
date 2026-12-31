/* Copyright (C) 2025 LibrePods contributors; Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import android.content.Intent
import android.os.SystemClock
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import io.github.n0rthisle.applepods.presentation.components.*
import io.github.n0rthisle.applepods.utils.LogCollector
import io.github.n0rthisle.applepods.utils.LogPreview
import io.github.n0rthisle.applepods.utils.exportLogAsZip
import io.github.n0rthisle.applepods.utils.formatFileSize
import io.github.n0rthisle.applepods.utils.readLogPreview
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.*
import top.yukonga.miuix.kmp.glass.GlassBottomSheet
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole.Destructive
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal fun formatCaptureDuration(elapsedMillis: Long): String {
    val totalSeconds = elapsedMillis.coerceAtLeast(0L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

internal fun LogCollector.CaptureResult.summaryText(): String {
    val code = reason.substringBefore(':')
    if (code == "user_stop" || code == "notification_stop" || code == "stopped_before_logcat_start") {
        return when (status) {
            LogCollector.Status.COMPLETE -> "采集已停止，日志已保存"
            LogCollector.Status.PARTIAL -> "采集已停止，已保存部分日志"
            LogCollector.Status.FAILED -> "采集失败，请查看日志中的诊断信息"
        }
    }
    val detail = when (code) {
        "root_unavailable" -> "未获得 Root 权限"
        "root_timeout" -> "等待 Root 授权超时"
        "size_limit" -> "达到大小上限"
        "stop_drain_timeout" -> "结束采集超时"
        "logcat_start_timeout" -> "启动采集超时"
        "logcat_exited_unexpectedly" -> "系统日志进程意外退出"
        "initialization_failed" -> "无法初始化采集"
        "finalization_failed" -> "日志未能完整保存"
        "capture_already_running" -> "采集正在进行中"
        else -> "请查看日志中的诊断信息"
    }
    return when (status) {
        LogCollector.Status.COMPLETE -> "采集完成"
        LogCollector.Status.PARTIAL -> "采集部分完成：$detail"
        LogCollector.Status.FAILED -> "采集失败：$detail"
    }
}

@Immutable
private data class LogFileItem(
    val file: File,
    val formattedDate: String,
    val formattedSize: String,
    val isPartial: Boolean,
)

@Composable
fun TroubleshootingScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val collector = remember { LogCollector.getInstance(context) }
    val capture by collector.captureState.collectAsState()
    var logs by remember { mutableStateOf<List<LogFileItem>>(emptyList()) }
    var refresh by remember { mutableIntStateOf(0) }
    var viewing by remember { mutableStateOf<File?>(null) }
    var deleting by remember { mutableStateOf<File?>(null) }
    var deleteAll by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<LogPreview?>(null) }
    var previewError by remember { mutableStateOf<String?>(null) }
    var showContentLoading by remember { mutableStateOf(false) }
    var pendingExportPath by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }

    LaunchedEffect(capture, refresh) {
        logs = withContext(Dispatchers.IO) {
            val formatter = SimpleDateFormat("yyyy年MM月dd日 HH:mm", Locale.SIMPLIFIED_CHINESE)
            File(context.filesDir, "logs").listFiles()?.filter {
                it.isFile && it.name.endsWith(".txt") && it != capture.activeFile
            }?.sortedByDescending { it.lastModified() }?.map { file ->
                LogFileItem(
                    file = file,
                    formattedDate = formatter.format(Date(file.lastModified())),
                    formattedSize = formatFileSize(file.length()),
                    isPartial = file.name.endsWith(".partial.txt"),
                )
            }.orEmpty()
        }
    }

    LaunchedEffect(viewing) {
        preview = null
        previewError = null
        showContentLoading = false
        viewing?.let { file ->
            val loader = launch {
                delay(120L)
                showContentLoading = true
            }
            runCatching {
                withContext(Dispatchers.IO) { readLogPreview(file) }
            }.onSuccess {
                preview = it
            }.onFailure {
                previewError = "无法读取日志内容。"
            }
            loader.cancel()
            showContentLoading = false
        }
    }

    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        val path = pendingExportPath
        pendingExportPath = null
        if (uri != null && path != null) scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use { out ->
                        File(path).inputStream().use { it.copyTo(out) }
                    }
                }.isSuccess
            }
            toast(if (ok) "日志已保存" else "日志保存失败，请稍后重试。")
        }
    }

    fun share(file: File) {
        scope.launch {
            val (target, mimeType) = withContext(Dispatchers.IO) {
                runCatching {
                    exportLogAsZip(file, File(context.cacheDir, "log_exports")) to "application/zip"
                }.getOrElse {
                    file to "text/plain"
                }
            }
            val uri = runCatching {
                FileProvider.getUriForFile(context, "${context.packageName}.provider", target)
            }.getOrNull()
            if (uri == null) {
                toast("无法生成分享链接。")
                return@launch
            }
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            runCatching { context.startActivity(Intent.createChooser(intent, "分享日志文件")) }
                .onFailure { toast("没有可用的分享应用。") }
        }
    }

    val summary = capture.result?.summaryText()
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = secondaryListPadding(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Card(Modifier.fillMaxWidth(), insideMargin = PaddingValues(20.dp)) {
                Column(Modifier.fillMaxWidth().animateContentSize()) {
                    Text("诊断日志", style = MiuixTheme.textStyles.title3)
                    Text(
                        "采集不会改变蓝牙或耳机状态。开始后复现问题，可随时标记时间点，完成后停止采集。",
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(vertical = 12.dp),
                    )
                    if (capture.running) {
                        CaptureRecordingBanner(
                            stopping = capture.stopping,
                            startedAtElapsedMs = capture.startedAtElapsedMs,
                            markerCount = capture.markerCount,
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            TextButton(
                                text = "标记时间点",
                                onClick = {
                                    val idx = collector.addMarker()
                                    if (idx > 0) toast("已标记问题时间点 #$idx")
                                },
                                enabled = !capture.stopping,
                                modifier = Modifier.weight(1f),
                            )
                            CaptureStopButton(
                                stopping = capture.stopping,
                                onClick = { collector.stopLogCollection() },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    } else {
                        summary?.let {
                            Text(
                                it,
                                style = MiuixTheme.textStyles.body2,
                                modifier = Modifier.padding(bottom = 12.dp),
                            )
                        }
                        TextButton(
                            "开始采集",
                            onClick = { collector.startLogCollection() },
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.textButtonColorsPrimary(),
                        )
                    }
                    capture.result?.file?.takeIf { !capture.running && it.isFile }?.let { file ->
                        Row(
                            Modifier.fillMaxWidth().padding(top = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            TextButton("分享", { share(file) }, Modifier.weight(1f))
                            TextButton(
                                "保存",
                                {
                                    pendingExportPath = file.absolutePath
                                    save.launch(file.name)
                                },
                                Modifier.weight(1f),
                            )
                        }
                    }
                }
            }
        }
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "已保存日志（${logs.size}）",
                    style = MiuixTheme.textStyles.footnote1,
                    modifier = Modifier.weight(1f).padding(vertical = 10.dp),
                )
                if (logs.isNotEmpty()) {
                    TextButton(
                        "全部删除",
                        { deleteAll = true },
                        colors = ButtonDefaults.textButtonColors(
                            color = Color.Transparent,
                            textColor = MiuixTheme.colorScheme.error,
                        ),
                        insideMargin = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
                        textStyle = MiuixTheme.textStyles.body2,
                        minHeight = 48.dp,
                    )
                }
            }
        }
        if (logs.isEmpty()) item(key = "empty", contentType = "empty") {
            StyledListItem(name = "暂无日志", description = "采集完成的日志会显示在这里。", onClick = null)
        }
        items(logs, key = { it.file.absolutePath }, contentType = { "log" }) { entry ->
            val file = entry.file
            val metadata = buildString {
                append(entry.formattedDate)
                append(" · ")
                append(entry.formattedSize)
                if (entry.isPartial) append(" · 未完整结束")
            }
            Card(Modifier.fillMaxWidth()) {
                BasicComponent(
                    insideMargin = PaddingValues(start = 20.dp, end = 20.dp, top = 20.dp, bottom = 16.dp),
                    onClick = { viewing = file },
                ) {
                    Text(
                        file.name,
                        style = MiuixTheme.textStyles.body2,
                        maxLines = 1,
                        overflow = TextOverflow.MiddleEllipsis,
                    )
                    Text(
                        metadata,
                        modifier = Modifier.padding(top = 4.dp),
                        style = MiuixTheme.textStyles.footnote1,
                        color = if (entry.isPartial) {
                            MiuixTheme.colorScheme.error
                        } else {
                            MiuixTheme.colorScheme.onSurfaceVariantSummary
                        },
                    )
                }
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton("查看", { viewing = file }, Modifier.weight(1f))
                    TextButton(
                        "删除",
                        { deleting = file },
                        Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColors(
                            color = MiuixTheme.colorScheme.error.copy(alpha = 0.1f),
                            textColor = MiuixTheme.colorScheme.error,
                        ),
                    )
                }
            }
        }
    }

    LogPreviewSheet(
        file = viewing,
        preview = preview,
        error = previewError,
        loading = showContentLoading,
        onShare = { viewing?.let(::share) },
        onSave = {
            viewing?.let {
                pendingExportPath = it.absolutePath
                save.launch(it.name)
            }
        },
        onDismiss = { viewing = null },
    )

    GlassDialog(
        backdrop = LocalPageBackdrop.current,
        show = deleting != null || deleteAll,
        title = if (deleteAll) "删除全部日志" else "删除日志",
        summary = "确定删除所选日志吗？此操作无法撤销。",
        onDismissRequest = {
            deleting = null
            deleteAll = false
        },
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            GlassAction("取消", { deleting = null; deleteAll = false }, Modifier.weight(1f))
            GlassAction(
                "删除",
                {
                    val targets = if (deleteAll) logs.map { it.file } else listOfNotNull(deleting)
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { targets.count { it.delete() } }
                        toast("已删除 $deleted 个日志文件")
                        refresh++
                    }
                    deleting = null
                    deleteAll = false
                },
                Modifier.weight(1f),
                role = Destructive,
            )
        }
    }
}

@Composable
private fun LogPreviewSheet(
    file: File?,
    preview: LogPreview?,
    error: String?,
    loading: Boolean,
    onShare: () -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassBottomSheet(
        show = file != null,
        title = file?.name,
        backdrop = LocalPageBackdrop.current,
        onDismissRequest = onDismiss,
    ) { headerPadding ->
        Column(Modifier.fillMaxWidth()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .padding(headerPadding),
            ) {
                when {
                    preview != null -> LazyColumn(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        if (preview.truncated) {
                            item(key = "truncated_notice") {
                                Text(
                                    "大文件预览模式：仅展示开头与结尾，完整日志共 ${formatFileSize(preview.totalBytes)}。",
                                    style = MiuixTheme.textStyles.footnote1,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    modifier = Modifier.padding(bottom = 8.dp),
                                )
                            }
                        }
                        if (preview.lines.isEmpty()) {
                            item(key = "empty_log") {
                                Text(
                                    "日志内容为空。",
                                    style = MiuixTheme.textStyles.body2,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                )
                            }
                        } else {
                            itemsIndexed(
                                preview.lines,
                                key = { index, _ -> index },
                            ) { _, line ->
                                Text(
                                    line,
                                    style = MiuixTheme.textStyles.body2.copy(fontFamily = FontFamily.Monospace),
                                )
                            }
                        }
                    }
                    error != null -> Text(
                        error,
                        style = MiuixTheme.textStyles.body2,
                        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
                    )
                    loading -> Box(
                        Modifier.fillMaxWidth().padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        InfiniteProgressIndicator(
                            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                            size = 20.dp,
                        )
                    }
                }
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
                    .padding(top = 16.dp, bottom = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassAction("分享", onShare, Modifier.weight(1f))
                GlassAction("保存", onSave, Modifier.weight(1f))
                GlassAction("关闭", onDismiss, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun CaptureRecordingBanner(
    stopping: Boolean,
    startedAtElapsedMs: Long?,
    markerCount: Int,
) {
    val startRef = remember(startedAtElapsedMs) {
        startedAtElapsedMs ?: SystemClock.elapsedRealtime()
    }
    var elapsedMs by remember(startRef) {
        mutableLongStateOf((SystemClock.elapsedRealtime() - startRef).coerceAtLeast(0L))
    }
    LaunchedEffect(startRef, stopping) {
        elapsedMs = (SystemClock.elapsedRealtime() - startRef).coerceAtLeast(0L)
        while (!stopping) {
            val nextTickDelay = 1_000L - (elapsedMs % 1_000L)
            delay(nextTickDelay.coerceIn(100L, 1_000L))
            elapsedMs = (SystemClock.elapsedRealtime() - startRef).coerceAtLeast(0L)
        }
    }

    val accentColor = MiuixTheme.colorScheme.error
    val bannerColor = if (stopping) {
        MiuixTheme.colorScheme.secondaryContainer
    } else {
        accentColor.copy(alpha = 0.08f)
    }
    val labelColor = if (stopping) MiuixTheme.colorScheme.onSurface else accentColor
    val timerColor = if (stopping) MiuixTheme.colorScheme.onSurfaceVariantSummary else accentColor
    val statusText = when {
        stopping -> "正在保存日志…"
        markerCount > 0 -> "正在采集日志 · 已标记 $markerCount 次"
        else -> "正在采集日志"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(bannerColor)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        RecordingIndicatorDot(active = !stopping, color = accentColor)
        Text(
            text = statusText,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            color = labelColor,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = formatCaptureDuration(elapsedMs),
            style = MiuixTheme.textStyles.body2.copy(
                fontFeatureSettings = "tnum",
                fontWeight = FontWeight.Medium,
            ),
            color = timerColor,
        )
    }
}

@Composable
private fun RecordingIndicatorDot(active: Boolean, color: Color) {
    Box(Modifier.size(14.dp), contentAlignment = Alignment.Center) {
        if (active) {
            val transition = rememberInfiniteTransition(label = "log_capture_pulse")
            val pulse by transition.animateFloat(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = infiniteRepeatable(
                    animation = tween(durationMillis = 1_100, easing = FastOutSlowInEasing),
                    repeatMode = RepeatMode.Reverse,
                ),
                label = "pulse",
            )
            Box(
                Modifier
                    .size(14.dp)
                    .background(color.copy(alpha = 0.10f + 0.24f * pulse), CircleShape)
            )
            Box(
                Modifier
                    .size(8.dp)
                    .background(color.copy(alpha = 0.72f + 0.28f * pulse), CircleShape)
            )
        } else {
            Box(
                Modifier
                    .size(8.dp)
                    .background(
                        MiuixTheme.colorScheme.onSurfaceVariantSummary.copy(alpha = 0.45f),
                        CircleShape,
                    )
            )
        }
    }
}

@Composable
private fun CaptureStopButton(
    stopping: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeColor = MiuixTheme.colorScheme.error
    val disabledTextColor = MiuixTheme.colorScheme.onSurfaceVariantSummary
    Button(
        onClick = onClick,
        enabled = !stopping,
        modifier = modifier,
        colors = ButtonDefaults.buttonColors(
            color = activeColor.copy(alpha = 0.12f),
            disabledColor = MiuixTheme.colorScheme.secondaryContainer,
            contentColor = activeColor,
            disabledContentColor = disabledTextColor,
        ),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (stopping) {
                InfiniteProgressIndicator(
                    color = disabledTextColor,
                    size = 16.dp,
                    strokeWidth = 1.8.dp,
                    orbitingDotSize = 1.8.dp,
                )
            }
            Text(
                text = if (stopping) "正在停止…" else "停止采集",
                style = MiuixTheme.textStyles.button,
                color = if (stopping) disabledTextColor else activeColor,
            )
        }
    }
}
