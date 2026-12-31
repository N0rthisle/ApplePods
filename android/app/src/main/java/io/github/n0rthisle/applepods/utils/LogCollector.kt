/*
    LibrePods - AirPods liberated from Apple’s ecosystem
    Copyright (C) 2025 LibrePods contributors

    This program is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    any later version.

    This program is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package io.github.n0rthisle.applepods.utils

import android.Manifest
import android.app.KeyguardManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.n0rthisle.applepods.BuildConfig
import io.github.n0rthisle.applepods.MainActivity
import io.github.n0rthisle.applepods.R
import io.github.n0rthisle.applepods.data.XposedRemotePrefProvider
import io.github.n0rthisle.applepods.milink.MiLinkAirPodsBridgeContract
import io.github.n0rthisle.applepods.notifications.ConnectionIsland
import io.github.n0rthisle.applepods.notifications.ConnectionNotification
import io.github.n0rthisle.applepods.presentation.screens.systemVersion
import io.github.n0rthisle.applepods.services.NotificationAnnouncementService
import io.github.n0rthisle.applepods.services.ServiceManager
import io.github.n0rthisle.applepods.xiaomifix.NATIVE_POPUP_HOST_PACKAGE
import io.github.n0rthisle.applepods.xiaomifix.XiaomiFixModule
import java.io.File
import java.text.SimpleDateFormat
import java.time.Instant
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class LogCollector private constructor(context: Context) {
    private val context = context.applicationContext
    private val stopReason = AtomicReference<String?>(null)
    private val running = AtomicBoolean(false)
    private val activeSessionId = AtomicReference<String?>(null)
    private val markerSequence = AtomicInteger(0)
    private val pendingMarkers = ConcurrentLinkedQueue<Pair<Int, String>>()
    private var activeCaptureJob: Deferred<CaptureResult>? = null

    data class CaptureState(
        val running: Boolean = false,
        val stopping: Boolean = false,
        val startedAtElapsedMs: Long? = null,
        val activeFile: File? = null,
        val markerCount: Int = 0,
        val result: CaptureResult? = null,
    )

    private val _captureState = MutableStateFlow(CaptureState())
    val captureState = _captureState.asStateFlow()

    enum class Status { COMPLETE, PARTIAL, FAILED }
    data class CaptureResult(val file: File?, val status: Status, val reason: String, val lineCount: Long)

    private data class PackageSnapshot(
        val key: String,
        val packageName: String,
        val uid: String?,
        val version: String,
    )

    private data class StartProbeBundle(
        val relevantUids: LinkedHashMap<String, String>,
        val packageVersions: Map<String, String>,
        val hyperOsVersion: String,
        val miuiVersion: String,
    )

    private fun queryPackageSnapshots(): List<PackageSnapshot> {
        val pm = context.packageManager
        fun readOne(key: String, packageName: String): PackageSnapshot = runCatching {
            val info = pm.getPackageInfo(packageName, 0)
            val uid = info.applicationInfo?.uid?.toString()
            val versionName = info.versionName ?: "unknown"
            PackageSnapshot(key, packageName, uid, "$versionName (${info.longVersionCode})")
        }.getOrElse {
            PackageSnapshot(key, packageName, null, "not-installed-or-unavailable")
        }

        val bluetoothPkg = listOf("com.android.bluetooth", "com.google.android.bluetooth")
            .map { readOne("bluetooth", it) }
            .firstOrNull { it.uid != null }
            ?: PackageSnapshot("bluetooth", "com.android.bluetooth", null, "not-installed-or-unavailable")

        return listOf(
            bluetoothPkg,
            readOne("xiaomi-bluetooth", NATIVE_POPUP_HOST_PACKAGE),
            readOne("milink", MiLinkAirPodsBridgeContract.MI_LINK_PACKAGE),
            readOne("keep", KEEP_PACKAGE),
            readOne("xiaomi-tts", NotificationAnnouncementService.XIAOMI_TTS_PACKAGE),
        )
    }

    private fun collectStartProbeBundle(
        commandReports: MutableList<String>,
        cancelled: () -> Boolean,
    ): StartProbeBundle {
        val snapshots = queryPackageSnapshots()
        val uids = linkedMapOf(
            "applepods" to context.applicationInfo.uid.toString(),
            "android-system" to SYSTEM_UID,
        )
        val versions = linkedMapOf<String, String>()
        val unresolvedPackages = mutableListOf<PackageSnapshot>()
        for (snapshot in snapshots) {
            versions["${snapshot.key}(${snapshot.packageName})"] = snapshot.version
            if (snapshot.uid != null) {
                uids[snapshot.key] = snapshot.uid
            } else {
                unresolvedPackages.add(snapshot)
            }
        }

        // Batch audioserver UID, HyperOS props, and any PackageManager-hidden UID fallbacks into one su call.
        val script = buildString {
            appendLine("echo 'AUDIO_UID='\"\$(id -u audioserver 2>/dev/null)\"")
            appendLine("echo 'MI_OS='\"\$(getprop ro.mi.os.version.name 2>/dev/null)\"")
            appendLine("echo 'MIUI_VER='\"\$(getprop ro.miui.ui.version.name 2>/dev/null)\"")
            if (unresolvedPackages.isNotEmpty()) {
                appendLine("echo 'PKG_UIDS_BEGIN'")
                for (snapshot in unresolvedPackages) {
                    val pkg = snapshot.packageName
                    if (pkg.matches(PACKAGE_NAME_PATTERN)) {
                        appendLine("cmd package list packages -U $pkg 2>/dev/null")
                    }
                }
                appendLine("echo 'PKG_UIDS_END'")
            }
        }
        val probe = executeRootCommand(script, commandReports, cancelled = cancelled)
        var hyperOs = ""
        var miui = ""
        val pkgLines = mutableListOf<String>()
        var inPkgBlock = false
        for (line in probe.lineSequence()) {
            when {
                line == "PKG_UIDS_BEGIN" -> inPkgBlock = true
                line == "PKG_UIDS_END" -> inPkgBlock = false
                inPkgBlock -> pkgLines.add(line)
                line.startsWith("AUDIO_UID=") -> {
                    val value = line.removePrefix("AUDIO_UID=").trim()
                    if (value.matches(Regex("\\d+"))) uids["audioserver"] = value
                }
                line.startsWith("MI_OS=") -> hyperOs = line.removePrefix("MI_OS=").trim()
                line.startsWith("MIUI_VER=") -> miui = line.removePrefix("MIUI_VER=").trim()
            }
        }
        if (pkgLines.isNotEmpty()) {
            val pkgOutput = pkgLines.joinToString("\n")
            for (snapshot in unresolvedPackages) {
                parseExactPackageUid(pkgOutput, snapshot.packageName)?.let { uids[snapshot.key] = it }
            }
        }

        return StartProbeBundle(
            relevantUids = uids,
            packageVersions = versions,
            hyperOsVersion = hyperOs,
            miuiVersion = miui,
        )
    }

    private fun buildDiagnosticHeader(
        bundle: StartProbeBundle,
        commandReports: MutableList<String>,
        cancelled: () -> Boolean,
    ): String {
        val relevantUids = bundle.relevantUids
        val headTrackerInfo = executeRootCommand(
            headTrackerCommand(context.applicationInfo.sourceDir, "--probe"),
            commandReports,
            cancelled = cancelled,
        )
        val settings = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        val announcementsEnabled = settings.getBoolean(NotificationAnnouncementService.PREFERENCE_ENABLED, false)
        val notificationAccess = runCatching {
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        }.getOrDefault(false)
        val keyguardLocked = runCatching {
            context.getSystemService(KeyguardManager::class.java).isKeyguardLocked
        }.getOrDefault(false)
        val xiaomiTtsAvailable = runCatching {
            NotificationAnnouncementService.isXiaomiTtsAvailable(context)
        }.getOrDefault(false)
        val xposedSummary = buildXposedSummary()
        val permissionsSummary = buildPermissionsSummary()
        val settingsSummary = buildNonSensitiveSettingsSummary(settings)

        return buildString {
            appendLine("============================================================")
            appendLine("ApplePods diagnostic report")
            appendLine("capturedAtUtc=${Instant.now()}")
            appendLine(
                "app=${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}), " +
                    "flavor=${BuildConfig.FLAVOR}, buildType=${BuildConfig.BUILD_TYPE}"
            )
            appendLine(
                "device=${Build.MANUFACTURER} ${Build.MODEL}, " +
                    "android=${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT}), " +
                    "system=${systemVersion(Build.MANUFACTURER, Build.VERSION.INCREMENTAL, Build.DISPLAY)}, " +
                    "incremental=${Build.VERSION.INCREMENTAL}, build=${Build.DISPLAY}"
            )
            if (bundle.hyperOsVersion.isNotEmpty() || bundle.miuiVersion.isNotEmpty()) {
                appendLine("xiaomiOsProps=ro.mi.os.version.name:${bundle.hyperOsVersion.ifEmpty { "-" }},ro.miui.ui.version.name:${bundle.miuiVersion.ifEmpty { "-" }}")
            }
            appendLine("root=verified uid 0")
            appendLine("xposed=$xposedSummary")
            appendLine("permissions=$permissionsSummary")
            appendLine("settingsSummary=$settingsSummary")
            appendLine("historyRequestedSeconds=60 (buffers=main,system,events,crash; limited by available logcat buffers)")
            appendLine("restartHistoryRequestedSeconds=1800 (selected lifecycle tags; limited by system buffers)")
            appendLine("crashHistory=bounded crash buffer filtered to relevant processes")
            appendLine("processEvidence=rolling 64KiB app journal (with uncaught exception hook), Android start/exit history, async root process/thread samples every 30s during capture")
            appendLine("restartAttribution=system start reason/caller plus app lifecycle; unknown if the OS did not record it")
            appendLine("captureCannotSurviveAppForceStop=true; restart collection after reproduction to include persisted evidence")
            appendLine("bluetoothEvidence=logcat across UIDs, cached state every 5s and at connection/marker events, targeted bluetooth_manager dump at start/end, recent in-memory AACP packets")
            appendLine("hciSnoopPackets=not collected; earbud internal decisions may be unavailable")
            appendLine("timeZone=${java.util.TimeZone.getDefault().id}")
            appendLine("maxCaptureBytes=16777216")
            appendLine("hookLogTransport=Android logcat mirror across ApplePods* tags (MiLink, XiaomiFix, NativePopup, Connection, Hook, KeepHR, Spectrum)")
            appendLine("milinkUid=${relevantUids["milink"] ?: "unavailable"}")
            appendLine("xiaomiBluetoothUid=${relevantUids["xiaomi-bluetooth"] ?: "unavailable"}")
            appendLine(
                "unavailableLogSources=" +
                    listOf("bluetooth", "xiaomi-bluetooth", "milink", "keep", "xiaomi-tts", "audioserver")
                        .filterNot(relevantUids::containsKey).joinToString(",")
            )
            appendLine("notificationAnnouncementsEnabled=$announcementsEnabled")
            appendLine("notificationListenerAccess=$notificationAccess")
            appendLine("keyguardLockedAtCaptureStart=$keyguardLocked")
            appendLine("xiaomiTtsAvailable=$xiaomiTtsAvailable")
            appendLine("notificationTracePrivacy=message title, sender, and body are omitted from ApplePods traces; xiaomi-tts logcat is restricted to W/E/F")
            appendLine("proximityKeyPrivacy=IRK and BLE encryption keys are redacted from AACP logs and packet history")
            appendLine(
                "capturedUids=" + relevantUids.entries.joinToString(",") { (name, uid) ->
                    "$name:$uid"
                }
            )
            appendLine(
                "systemLogFilter=audio routing, media focus/session, spatializer, " +
                    "Bluetooth manager, notification announcement trace, ApplePods* hook tags, " +
                    "and relevant process lifecycle events"
            )
            appendLine("packageVersions:")
            bundle.packageVersions.forEach { (key, version) -> appendLine("  $key=$version") }
            appendLine("commandDiagnostics:")
            commandReports.forEach { appendLine(it) }
            appendLine("bundledHeadTracker:")
            appendLine(headTrackerInfo)
            appendLine("Note: logs may contain Bluetooth device names or addresses; review before sharing.")
            appendLine("============================================================")
            appendLine()
        }
    }

    private fun buildXposedSummary(): String {
        val service = XposedServiceHolder.service
        return if (service == null) {
            "bound=false,stateAvailable=${XposedState.isAvailable},bluetoothScopeEnabled=${XposedState.bluetoothScopeEnabled}"
        } else {
            runCatching {
                val scope = service.scope.sorted().joinToString(",")
                "bound=true,framework=${service.frameworkName} ${service.frameworkVersion} " +
                    "(${service.frameworkVersionCode}),api=${service.apiVersion}," +
                    "bluetoothScopeEnabled=${XposedState.bluetoothScopeEnabled},scope=[$scope]"
            }.getOrElse {
                "bound=true,error=${it.javaClass.simpleName},bluetoothScopeEnabled=${XposedState.bluetoothScopeEnabled}"
            }
        }
    }

    private fun buildPermissionsSummary(): String {
        fun granted(permission: String): Boolean =
            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
        val ignoringBatteryOpt = runCatching {
            context.getSystemService(PowerManager::class.java)
                .isIgnoringBatteryOptimizations(context.packageName)
        }.getOrDefault(false)
        return "btConnect=${granted(Manifest.permission.BLUETOOTH_CONNECT)}," +
            "btScan=${granted(Manifest.permission.BLUETOOTH_SCAN)}," +
            "btAdvertise=${granted(Manifest.permission.BLUETOOTH_ADVERTISE)}," +
            "phoneState=${granted(Manifest.permission.READ_PHONE_STATE)}," +
            "postNotifications=${granted(Manifest.permission.POST_NOTIFICATIONS)}," +
            "ignoringBatteryOpt=$ignoringBatteryOpt"
    }

    private fun buildNonSensitiveSettingsSummary(settings: android.content.SharedPreferences): String {
        // Explicit allowlist only: never export IRK, ENC_KEY, serial numbers, or arbitrary keys.
        val remotePrefs = runCatching { XposedRemotePrefProvider.create() }.getOrNull()
        val vendorIdHook = runCatching { remotePrefs?.getBoolean("vendor_id_hook", false) }.getOrNull()
        val nativePopups = runCatching {
            remotePrefs?.getBoolean(XiaomiFixModule.PREFERENCE_NATIVE_CONNECTION_POPUPS, false)
        }.getOrNull()
        return buildString {
            append("earDetection=${settings.getBoolean("automatic_ear_detection", true)}")
            append(",disconnectNotWearing=${settings.getBoolean("disconnect_when_not_wearing", false)}")
            append(",headGestures=${settings.getBoolean("head_gestures", true)}")
            append(",convAwarenessPause=${settings.getBoolean("conversational_awareness_pause_music", false)}")
            append(",takeoverIdle=${settings.getBoolean("takeover_when_idle", false)}")
            append(",takeoverMusic=${settings.getBoolean("takeover_when_music", false)}")
            append(",takeoverCall=${settings.getBoolean("takeover_when_call", false)}")
            append(",takeoverMediaStart=${settings.getBoolean("takeover_when_media_start", false)}")
            append(",connectionNotification=${settings.getBoolean(ConnectionNotification.ENABLED, false)}")
            append(",nativeIsland=${ConnectionIsland.enabled(settings)}")
            append(",nativePopups=${nativePopups ?: "unknown"}")
            append(",vendorIdHook=${vendorIdHook ?: "unknown"}")
            append(",spatialMode=${SpatialAudioMode.fromPreferences(settings)}")
            append(",spatialEnabled=${SpatialAudioPreferences(settings).enabled}")
        }
    }

    /**
     * The worker owns its lifetime so cancelling a screen's await does not cancel finalization.
     * Calling while a capture is already active returns the in-flight capture instead of throwing.
     */
    @Synchronized
    fun startLogCollection(): Deferred<CaptureResult> {
        if (!running.compareAndSet(false, true)) {
            activeCaptureJob?.let { return it }
            return CoroutineScope(Dispatchers.IO).async {
                CaptureResult(_captureState.value.activeFile, Status.FAILED, "capture_already_running", 0)
            }
        }
        stopReason.set(null)
        markerSequence.set(0)
        pendingMarkers.clear()
        _captureState.value = CaptureState(
            running = true,
            startedAtElapsedMs = SystemClock.elapsedRealtime(),
        )
        val job = CoroutineScope(Dispatchers.IO).async {
            val result = try {
                collect()
            } catch (error: Exception) {
                CaptureResult(
                    _captureState.value.activeFile,
                    Status.FAILED,
                    "capture_failed:${error.message}",
                    0,
                )
            }
            synchronized(this@LogCollector) {
                running.set(false)
                activeSessionId.set(null)
                activeCaptureJob = null
                _captureState.value = CaptureState(result = result)
            }
            result
        }
        activeCaptureJob = job
        return job
    }

    @Synchronized
    fun stopLogCollection(reason: String = "user_stop") {
        if (running.get() && stopReason.compareAndSet(null, reason)) {
            _captureState.update { it.copy(stopping = true) }
        }
    }

    /** Writes a timestamped marker into logcat and queues an immediate state snapshot. */
    fun addMarker(label: String = "user_marker"): Int {
        if (!running.get() || stopReason.get() != null) return 0
        val sessionId = activeSessionId.get() ?: return 0
        val index = markerSequence.incrementAndGet()
        val safeLabel = label.replace(Regex("[\\r\\n]+"), " ").trim().take(64).ifEmpty { "user_marker" }
        Log.i(LOG_TAG, "<LogCollector:Marker:$sessionId:#$index:$safeLabel>")
        pendingMarkers.add(index to safeLabel)
        _captureState.update { if (it.running) it.copy(markerCount = index) else it }
        return index
    }

    private suspend fun collect(): CaptureResult {
        val sessionId = UUID.randomUUID().toString()
        activeSessionId.set(sessionId)
        val startedAt = System.currentTimeMillis()
        val historySince = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
            .format(Date(startedAt - 60_000))
        val baseName = "airpods_log_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            .format(Date(startedAt)) + "_" + sessionId.take(8)
        val logsDir = File(context.filesDir, "logs")
        val commandReports = mutableListOf<String>()
        val cancelled: () -> Boolean = { stopReason.get() != null }

        var capture: DiagnosticCaptureFile? = null
        var status = Status.FAILED
        var reason = "initialization_failed"
        var lineCount = 0L
        var miLinkLineCount = 0L
        var exitCode: Int? = null
        var liveConfirmed = false
        var stopMarkerObserved = false
        var rootVerified = false
        var connectionEvidenceCount = 0L
        val recentConnectionEvidence = ArrayDeque<String>()
        val notificationSession = CaptureNotificationSession(context, sessionId, startedAt)

        try {
            notificationSession.start()
            pruneOldLogs(logsDir, maxFiles = MAX_RETAINED_LOG_FILES, maxTotalBytes = MAX_RETAINED_LOG_BYTES)
            val sink = DiagnosticCaptureFile(
                logsDir,
                baseName,
                footerReserveBytes = 384L * 1024,
            )
            capture = sink
            _captureState.update { it.copy(activeFile = sink.file) }
            sink.append(
                "ApplePods diagnostic capture\nsessionId=$sessionId\n" +
                    "startedAtUtc=${Instant.ofEpochMilli(startedAt)}\n" +
                    "A missing CAPTURE_END footer means this capture was interrupted.\n\n"
            )
            sink.flush()
            sink.append(buildStateSnapshot("START"))
            sink.append(buildRecentPacketsSection("START"))
            sink.append(buildProcessHistory("START"))
            sink.flush()

            // Allow enough time for a first-time Root manager confirmation prompt.
            val root = runDiagnosticCommand(
                listOf("su", "-c", "id"),
                timeoutMillis = ROOT_CHECK_TIMEOUT_MS,
                cancelled = cancelled,
            )
            val probeBundle = if (root.failure == "cancelled") {
                null
            } else {
                val granted = root.succeeded && Regex("(?:^|\\s)uid=0(?:\\D|$)").containsMatchIn(root.output)
                RootAccessState.record(root, granted)
                if (!granted) {
                    status = Status.FAILED
                    reason = if (root.failure == "timeout") {
                        "root_timeout:${root.report()}"
                    } else {
                        "root_unavailable:${root.report()}"
                    }
                    null
                } else {
                    rootVerified = true
                    collectStartProbeBundle(commandReports, cancelled)
                }
            }

            if (rootVerified && probeBundle != null && !cancelled()) {
                sink.append(buildDiagnosticHeader(probeBundle, commandReports, cancelled))
                if (!cancelled()) sink.append(buildBluetoothDump("START", cancelled))
                if (!cancelled()) sink.append(buildRestartHistory(cancelled))
                if (!cancelled()) sink.append(buildCrashHistory(cancelled))
                if (!cancelled()) sink.append(ProcessDiagnostics.services(context, "START", cancelled))
                if (!cancelled()) sink.append(ProcessDiagnostics.snapshot(context, "START", cancelled))
                sink.flush()
            }

            if (!rootVerified) {
                if (cancelled()) {
                    status = stoppedStatus(liveConfirmed, stopMarkerObserved)
                    reason = "stopped_before_logcat_start:${stopReason.get()}"
                }
            } else if (cancelled()) {
                status = stoppedStatus(liveConfirmed, stopMarkerObserved)
                reason = "stopped_before_logcat_start:${stopReason.get()}"
            } else {
                val relevantUids = probeBundle!!.relevantUids
                val filteredSystemUids = setOfNotNull(relevantUids["android-system"], relevantUids["audioserver"])
                val warnOnlyUids = setOfNotNull(relevantUids["xiaomi-tts"]) -
                    filteredSystemUids - context.applicationInfo.uid.toString()
                val retainedUids = relevantUids.values.toSet()
                // Exclude noisy radio buffer; keep main, system, events, and crash.
                val command = "exec logcat -b main,system,events,crash -T '$historySince' -v threadtime,uid"
                val readyMarker = "<LogCollector:Ready:$sessionId>"
                val stopMarker = "<LogCollector:Stop:$sessionId>"
                val launchAt = SystemClock.elapsedRealtime()
                var stopAt: Long? = null
                var lastFlushAt = launchAt
                var lastSnapshotAt = launchAt
                var lastProcessSnapshotAt = launchAt
                var lastEventSnapshotAt = launchAt - 1_000
                val pendingProcessSnapshot = AtomicReference<String?>(null)
                var periodicProcessJob: Job? = null
                val probeScope = CoroutineScope(Dispatchers.IO)

                DiagnosticProcess(listOf("su", "-c", command)).use { process ->
                    Log.i(LOG_TAG, readyMarker)
                    while (true) {
                        val now = SystemClock.elapsedRealtime()
                        if (now - lastFlushAt >= 1_000) {
                            sink.flush()
                            lastFlushAt = now
                        }
                        if (stopReason.get() != null && stopAt == null) {
                            stopAt = now
                            Log.i(LOG_TAG, stopMarker)
                        }
                        if (stopAt != null && now - stopAt >= 2_500) {
                            reason = "stop_drain_timeout:${stopReason.get()}"
                            status = if (liveConfirmed) Status.PARTIAL else Status.FAILED
                            break
                        }

                        // Drain any completed async process snapshot without blocking logcat reads.
                        pendingProcessSnapshot.getAndSet(null)?.let { snapshot ->
                            if (!sink.append(snapshot)) {
                                status = Status.PARTIAL
                                reason = "size_limit"
                                break
                            }
                        }

                        // Drain any user-triggered markers and take an immediate state snapshot.
                        var marker = pendingMarkers.poll()
                        var hitSizeLimit = false
                        while (marker != null) {
                            val (idx, label) = marker
                            notificationSession.updateMarkerCount(idx)
                            if (!sink.append(
                                    "\nUSER_MARKER index=$idx label=$label atUtc=${Instant.now()}\n" +
                                        buildStateSnapshot("USER_MARKER_$idx")
                                )
                            ) {
                                status = if (liveConfirmed) Status.PARTIAL else Status.FAILED
                                reason = "size_limit"
                                hitSizeLimit = true
                                break
                            }
                            lastSnapshotAt = now
                            marker = pendingMarkers.poll()
                        }
                        if (hitSizeLimit) break

                        if (liveConfirmed && stopAt == null && now - lastSnapshotAt >= 5_000) {
                            if (!sink.append(buildStateSnapshot("PERIODIC"))) {
                                status = Status.PARTIAL
                                reason = "size_limit"
                                break
                            }
                            lastSnapshotAt = now
                        }
                        if (liveConfirmed && stopAt == null &&
                            now - lastProcessSnapshotAt >= PERIODIC_PROCESS_SNAPSHOT_INTERVAL_MS &&
                            periodicProcessJob?.isActive != true
                        ) {
                            lastProcessSnapshotAt = now
                            periodicProcessJob = probeScope.launch {
                                val snapshot = ProcessDiagnostics.snapshot(context, "PERIODIC", cancelled)
                                if (!cancelled()) {
                                    pendingProcessSnapshot.set(snapshot)
                                }
                            }
                        }
                        if (stopAt == null && !liveConfirmed && now - launchAt >= 10_000) {
                            reason = "logcat_start_timeout"
                            break
                        }
                        when (val event = process.poll()) {
                            is DiagnosticProcess.Event.Line -> {
                                val line = event.text
                                val parsed = parseLogLine(line)
                                if (!shouldKeepLogLine(parsed, line, filteredSystemUids, retainedUids, warnOnlyUids)) {
                                    continue
                                }
                                if (!sink.append(line + "\n")) {
                                    status = if (liveConfirmed) Status.PARTIAL else Status.FAILED
                                    reason = "size_limit"
                                    break
                                }
                                if (parsed != null) {
                                    lineCount++
                                    if (parsed.tag == "ApplePodsMiLink") {
                                        miLinkLineCount++
                                    }
                                    val connectionEvent = connectionEventKind(parsed, line)
                                    if (connectionEvent != null) {
                                        connectionEvidenceCount++
                                        if (recentConnectionEvidence.size == 16) recentConnectionEvidence.removeFirst()
                                        recentConnectionEvidence.addLast("$connectionEvent ${line.take(512)}")
                                        // History is retained as evidence; a current snapshot cannot reconstruct past state.
                                        if (liveConfirmed && stopAt == null && now - lastEventSnapshotAt >= 1_000) {
                                            if (!sink.append(
                                                    "\nCONNECTION_EVENT kind=$connectionEvent\nsourceLog=${line.take(768)}\n" +
                                                        buildStateSnapshot("CONNECTION_EVENT")
                                                )
                                            ) {
                                                status = Status.PARTIAL
                                                reason = "size_limit"
                                                break
                                            }
                                            lastEventSnapshotAt = now
                                            lastSnapshotAt = now
                                        }
                                    }
                                }
                                if (line.contains(readyMarker)) liveConfirmed = true
                                if (stopAt != null && line.contains(stopMarker)) {
                                    stopMarkerObserved = true
                                    status = stoppedStatus(liveConfirmed, stopMarkerObserved)
                                    reason = stopReason.get() ?: "user_stop"
                                    break
                                }
                            }
                            is DiagnosticProcess.Event.End -> {
                                exitCode = process.exitCode()
                                reason = "logcat_exited_unexpectedly" +
                                    (event.error?.let { ":$it" } ?: "")
                                status = if (liveConfirmed) Status.PARTIAL else Status.FAILED
                                break
                            }
                            null -> Unit
                        }
                    }
                }
                periodicProcessJob?.cancel()
            }
        } catch (error: Exception) {
            status = if (liveConfirmed) Status.PARTIAL else Status.FAILED
            reason = error.javaClass.simpleName + ": " + error.message
        }

        val sink = capture ?: run {
            notificationSession.close()
            return CaptureResult(null, status, reason, lineCount)
        }
        return try {
            if (rootVerified) {
                sink.append(buildBluetoothDump("END"), footer = true)
                sink.append(ProcessDiagnostics.snapshot(context, "END"), footer = true)
                sink.append(ProcessDiagnostics.services(context, "END"), footer = true)
            }
            sink.append(buildProcessHistory("END"), footer = true)
            sink.append(buildStateSnapshot("END"), footer = true)
            sink.append(buildRecentPacketsSection("END"), footer = true)
            sink.append(
                "\nCONNECTION_EVIDENCE\nrecordCount=$connectionEvidenceCount (related records may describe the same event)\n" +
                    "rootCause=not inferred; reason codes and cached state do not prove a takeover\n" +
                    recentConnectionEvidence.joinToString("\n") + "\nEND_CONNECTION_EVIDENCE\n",
                footer = true,
            )
            check(
                sink.append(
                    "\nCAPTURE_END\nstatus=$status\nreason=$reason\n" +
                        "finishedAtUtc=${Instant.now()}\nlineCount=$lineCount\n" +
                        "markerCount=${markerSequence.get()}\n" +
                        "liveLogcatConfirmed=$liveConfirmed\nstopMarkerObserved=$stopMarkerObserved\n" +
                        "miLinkLineCount=$miLinkLineCount (zero does not prove the hook is absent)\n" +
                        "logcatExitCode=${exitCode ?: "not_observed"}\n" +
                        "bytesBeforeFooter=${sink.bytesWritten}\n",
                    footer = true,
                )
            ) { "Unable to write capture footer" }
            CaptureResult(sink.finish(), status, reason, lineCount)
        } catch (error: Exception) {
            CaptureResult(sink.file, Status.PARTIAL, "finalization_failed:${error.message}", lineCount)
        } finally {
            try { sink.close() } catch (_: Exception) {}
            notificationSession.close()
        }
    }

    private fun buildBluetoothDump(phase: String, cancelled: () -> Boolean = { false }): String {
        // Extract the adapter overview and key audio/connection profile sections rather than blindly
        // truncating raw dumpsys output at 8 KiB.
        val command = """
            dumpsys bluetooth_manager 2>&1 | awk '
              NR <= 60 { print; next }
              /^[ \t]*(Profile:|AdapterProperties|ActiveDeviceManager|A2dpService|HeadsetService|Avrcp|BluetoothA2dp|BluetoothHeadset|LeAudio|GattService|ActiveDevice|Bonded devices)/ {
                keep = 1; sectionLines = 0
              }
              keep {
                print
                sectionLines++
                if (sectionLines >= 45) keep = 0
              }
            '
        """.trimIndent()
        val result = runDiagnosticCommand(
            listOf("su", "-c", command),
            timeoutMillis = 3_000,
            maxChars = 24_576,
            cancelled = cancelled,
        )
        return "\nBLUETOOTH_MANAGER $phase\ncapturedAtUtc=${Instant.now()}\n" +
            "boundedDump=true; targetedSections=adapter,ActiveDeviceManager,A2dp,Headset,Avrcp,LeAudio,Gatt\n" +
            result.report() + "\nEND_BLUETOOTH_MANAGER\n"
    }

    private fun buildProcessHistory(phase: String): String =
        "\nPROCESS_HISTORY $phase\nat=${Instant.now()}\n" +
            ProcessLifecycleTrace.history(context) +
            "\nPERSISTED_PROCESS_JOURNAL (rolling; may include earlier boots)\n" +
            ProcessLifecycleTrace.persisted(context) + "\nEND_PROCESS_HISTORY\n"

    private fun buildRecentPacketsSection(phase: String): String {
        val packets = runCatching {
            ServiceManager.getService()?.recentPacketSnapshot() ?: "recentAacpPackets=service_unavailable"
        }.getOrElse { "recentAacpPacketsError=${it.javaClass.simpleName}" }
        return "\nRECENT_AACP_PACKETS $phase\n$packets\nEND_RECENT_AACP_PACKETS\n"
    }

    private fun buildRestartHistory(cancelled: () -> Boolean = { false }): String {
        val since = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)
            .format(Date(System.currentTimeMillis() - 30 * 60_000))
        val pkg = context.packageName
        require(pkg.matches(PACKAGE_NAME_PATTERN))
        val command = "set -o pipefail; logcat -d -b main,system,events,crash -T '$since' -v threadtime,uid " +
            "ActivityManager:I ActivityTaskManager:I am_proc_start:I am_proc_died:I am_kill:I am_crash:I am_anr:I " +
            "am_schedule_service_restart:I NotificationListeners:V ApplePodsProcess:I RootAvrcpTrace:I '*:S' 2>&1 " +
            "| { grep -F -e '$pkg' -e ApplePodsProcess -e RootAvrcpTrace -e NotificationListeners " +
            "-e 'logcat:' -e 'Permission denied'; rc=\$?; [ \$rc -le 1 ]; } | tail -n 240"
        val result = runDiagnosticCommand(
            listOf("su", "-c", command),
            timeoutMillis = 4_000,
            maxChars = 65_536,
            cancelled = cancelled,
        )
        val evidence = result.output.lineSequence().mapNotNull { RestartEvidence.classify(it, pkg) }
            .toList().takeLast(32).joinToString("\n")
        return "\nRESTART_SYSTEM_HISTORY\nat=${Instant.now()} requestedSinceLocal=$since\n" +
            "limit=240 matching lines; no lines means unavailable evidence, not proof of no restart\n" +
            result.report() + "\nRESTART_ATTRIBUTION\n" +
            "labels=explicit system events only; caller and component remain in sourceLog; records are not restart counts\n" +
            evidence.ifEmpty { "attribution=unknown_no_matching_system_record" } +
            "\nEND_RESTART_SYSTEM_HISTORY\n"
    }

    private fun buildCrashHistory(cancelled: () -> Boolean = { false }): String {
        val result = runDiagnosticCommand(
            listOf("su", "-c", "logcat -d -b crash -v threadtime,uid 2>&1"),
            timeoutMillis = 2_500,
            maxChars = 32_768,
            cancelled = cancelled,
        )
        val filtered = filterCrashBuffer(result.output, RELEVANT_PROCESS_NAMES, maxLines = 160)
        return "\nCRASH_BUFFER_HISTORY\nat=${Instant.now()}\n" +
            "exitCode=${result.exitCode ?: "unknown"}, failure=${result.failure ?: "none"}\n" +
            filtered.ifEmpty { "no_matching_crash_records" } +
            "\nEND_CRASH_BUFFER_HISTORY\n"
    }

    private suspend fun buildStateSnapshot(phase: String): String = withContext(Dispatchers.Main.immediate) {
        buildString {
            appendLine("\nSTATE_SNAPSHOT $phase")
            appendLine("capturedAtUtc=${Instant.now()}, elapsedRealtimeMs=${SystemClock.elapsedRealtime()}")
            appendLine("snapshotConsistency=best-effort cached state; no connection or playback changes")
            appendLine(
                "appPid=${android.os.Process.myPid()} appCpuTimeMs=${android.os.Process.getElapsedCpuTime()} " +
                    "backgroundStartBlocked=${BackgroundStartGuard.isBlocked(context)}"
            )
            runCatching {
                appendLine("keyguardLocked=${context.getSystemService(KeyguardManager::class.java).isKeyguardLocked}")
                val audio = context.getSystemService(AudioManager::class.java)
                appendLine("audioMode=${audio.mode}, musicActive=${audio.isMusicActive}")
                appendLine(
                    "availableAudioOutputTypes=" + audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                        .joinToString(",") { it.type.toString() }
                )
            }.onFailure { appendLine("audioSnapshotError=${it.javaClass.simpleName}:${it.message}") }
            runCatching {
                appendLine(ServiceManager.getService()?.diagnosticStateSnapshot() ?: "airPodsService=unavailable")
            }.onFailure { appendLine("serviceSnapshotError=${it.javaClass.simpleName}:${it.message}") }
            appendLine("END_STATE_SNAPSHOT")
        }
    }

    private fun executeRootCommand(
        command: String,
        commandReports: MutableList<String>,
        cancelled: () -> Boolean,
    ): String {
        val result = runDiagnosticCommand(listOf("su", "-c", command), cancelled = cancelled)
        val summaryCommand = command.lineSequence().firstOrNull()?.take(120).orEmpty()
        commandReports.add(
            "command=$summaryCommand, exitCode=${result.exitCode ?: "unknown"}, failure=${result.failure ?: "none"}" +
                if (result.succeeded) "" else ", output=${result.output.take(1024).trim()}"
        )
        return if (result.succeeded) result.output else ""
    }

    private inner class CaptureNotificationSession(
        private val appContext: Context,
        sessionId: String,
        private val startedAtMillis: Long,
    ) {
        private val manager = runCatching {
            appContext.getSystemService(NotificationManager::class.java)
        }.getOrNull()
        private val stopAction = "${appContext.packageName}.LOG_CAPTURE_STOP.$sessionId"
        private val markerAction = "${appContext.packageName}.LOG_CAPTURE_MARKER.$sessionId"
        private var registered = false

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                when (intent.action) {
                    stopAction -> stopLogCollection("notification_stop")
                    markerAction -> addMarker("notification_marker")
                }
            }
        }

        fun start() {
            val nm = manager ?: return
            try {
                nm.createNotificationChannel(
                    NotificationChannel(
                        CAPTURE_NOTIFICATION_CHANNEL,
                        "诊断日志采集",
                        NotificationManager.IMPORTANCE_LOW,
                    )
                )
                val filter = IntentFilter().apply {
                    addAction(stopAction)
                    addAction(markerAction)
                }
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                registered = true
                post(markerCount = 0)
            } catch (_: Exception) {
                // Notification permission may be denied; capture still runs normally.
            }
        }

        fun updateMarkerCount(count: Int) {
            if (!registered) return
            try {
                post(markerCount = count)
            } catch (_: Exception) {
            }
        }

        fun close() {
            if (registered) {
                registered = false
                try {
                    appContext.unregisterReceiver(receiver)
                } catch (_: Exception) {
                }
            }
            try {
                manager?.cancel(CAPTURE_NOTIFICATION_ID)
            } catch (_: Exception) {
            }
        }

        private fun post(markerCount: Int) {
            val nm = manager ?: return
            val openApp = PendingIntent.getActivity(
                appContext,
                CAPTURE_NOTIFICATION_ID,
                Intent(appContext, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val markPending = PendingIntent.getBroadcast(
                appContext,
                CAPTURE_NOTIFICATION_ID + 1,
                Intent(markerAction).setPackage(appContext.packageName),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val stopPending = PendingIntent.getBroadcast(
                appContext,
                CAPTURE_NOTIFICATION_ID + 2,
                Intent(stopAction).setPackage(appContext.packageName),
                PendingIntent.FLAG_IMMUTABLE,
            )
            val text = if (markerCount > 0) {
                "正在采集，已标记 $markerCount 个时间点"
            } else {
                "复现问题后可在此直接标记或停止"
            }
            val notification = Notification.Builder(appContext, CAPTURE_NOTIFICATION_CHANNEL)
                .setSmallIcon(R.drawable.airpods)
                .setContentTitle("正在采集诊断日志")
                .setContentText(text)
                .setCategory(Notification.CATEGORY_STATUS)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setUsesChronometer(true)
                .setWhen(startedAtMillis)
                .setContentIntent(openApp)
                .addAction(Notification.Action.Builder(null, "标记时间点", markPending).build())
                .addAction(Notification.Action.Builder(null, "停止采集", stopPending).build())
                .build()
            nm.notify(CAPTURE_NOTIFICATION_ID, notification)
        }
    }

    internal data class ParsedLogLine(
        val uid: String,
        val priority: Char,
        val tag: String,
    )

    companion object {
        internal fun stoppedStatus(liveConfirmed: Boolean, stopMarkerObserved: Boolean): Status =
            if (liveConfirmed && stopMarkerObserved) Status.COMPLETE else Status.PARTIAL

        @Volatile private var instance: LogCollector? = null

        fun getInstance(context: Context): LogCollector = instance ?: synchronized(this) {
            instance ?: LogCollector(context).also { instance = it }
        }

        private const val LOG_TAG = "ApplePodsLogCollector"
        private const val KEEP_PACKAGE = "com.gotokeep.keep"
        private const val SYSTEM_UID = "1000"
        private const val ROOT_CHECK_TIMEOUT_MS = 15_000L
        private const val PERIODIC_PROCESS_SNAPSHOT_INTERVAL_MS = 30_000L
        private const val MAX_RETAINED_LOG_FILES = 12
        private const val MAX_RETAINED_LOG_BYTES = 64L * 1024 * 1024
        private const val CAPTURE_NOTIFICATION_CHANNEL = "diagnostic_log_capture"
        private const val CAPTURE_NOTIFICATION_ID = 2

        private val PACKAGE_NAME_PATTERN = Regex("[a-zA-Z0-9_.]+")
        private val APP_UID_PATTERN = Regex("^u(\\d+)_a(\\d+)$")
        private val THREADTIME_UID_PATTERN = Regex(
            "^\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+(\\S+)\\s+\\d+\\s+\\d+\\s+([VDIWEFAS])\\s+([^:]+):"
        )
        private val ROOT_HELPER_TAGS = setOf(
            "RootAvrcpTrace",
            "ApplePodsSpectrum",
        )
        private val RELEVANT_SYSTEM_TAG_PREFIXES = listOf(
            "Audio",
            "AS.",
            "Spatializer",
            "MediaFocus",
            "MediaSession",
            "BluetoothManager",
            "BtHelper",
            "APM_",
            "audio_hw",
            "ApplePods",
        )
        private val CROSS_UID_BLUETOOTH_TAG_PREFIXES = listOf(
            "bluetooth", "bt_", "btif", "btm_", "bta_", "l2c", "rfcomm", "avrcp",
            "a2dp", "headset", "btadapter", "adapterservice", "btgatt", "btscan",
            "vendor.qti.bluetooth", "vendor.qti.qhci", "applepods",
            "plgin_miuiaudioswitch", "miuibluetooth", "aircore", "btdevice",
        )
        private val PROCESS_LIFECYCLE_TAGS = setOf(
            "ActivityManager",
            "ActivityTaskManager",
            "am_proc_start",
            "am_schedule_service_restart",
            "am_anr",
            "am_crash",
            "am_kill",
            "am_proc_died",
        )
        private val RELEVANT_PROCESS_NAMES = listOf(
            "io.github.n0rthisle.applepods",
            "com.android.bluetooth",
            "com.google.android.bluetooth",
            "com.xiaomi.bluetooth",
            "com.gotokeep.keep",
            "com.milink.service",
            "com.xiaomi.mibrain.speech",
            "audioserver",
        )

        internal fun parseExactPackageUid(output: String, packageName: String): String? {
            val pattern = Regex("^package:${Regex.escape(packageName)}\\s+uid:(\\d+)\\b")
            return output.lineSequence()
                .mapNotNull { pattern.find(it.trim())?.groupValues?.get(1) }
                .firstOrNull()
        }

        internal fun parseLogLine(line: String): ParsedLogLine? {
            val match = THREADTIME_UID_PATTERN.find(line) ?: return null
            val rawUid = match.groupValues[1]
            val uid = normalizeUid(rawUid)
            val priority = match.groupValues[2].first()
            val tag = match.groupValues[3].trim()
            return ParsedLogLine(uid = uid, priority = priority, tag = tag)
        }

        private fun normalizeUid(rawUid: String): String = when (rawUid) {
            "root" -> "0"
            "system" -> "1000"
            "bluetooth" -> "1002"
            "audioserver" -> "1041"
            else -> {
                val appMatch = APP_UID_PATTERN.matchEntire(rawUid)
                if (appMatch != null) {
                    val userId = appMatch.groupValues[1].toLong()
                    val appId = appMatch.groupValues[2].toLong()
                    (userId * 100_000 + 10_000 + appId).toString()
                } else {
                    rawUid
                }
            }
        }

        internal fun shouldKeepLogLine(
            line: String,
            filteredSystemUids: Set<String>,
            retainedUids: Set<String>? = null,
            warnOnlyUids: Set<String> = emptySet(),
        ): Boolean = shouldKeepLogLine(
            parsed = parseLogLine(line),
            line = line,
            filteredSystemUids = filteredSystemUids,
            retainedUids = retainedUids,
            warnOnlyUids = warnOnlyUids,
        )

        internal fun shouldKeepLogLine(
            parsed: ParsedLogLine?,
            line: String,
            filteredSystemUids: Set<String>,
            retainedUids: Set<String>? = null,
            warnOnlyUids: Set<String> = emptySet(),
        ): Boolean {
            if (parsed == null) {
                return retainedUids == null || line.startsWith("---------") || line.startsWith("logcat:")
            }
            val uid = parsed.uid
            val priority = parsed.priority
            val tag = parsed.tag
            // Root helpers run as UID 0; only retain explicitly allowlisted helper tags.
            if (uid == "0") return tag in ROOT_HELPER_TAGS
            if (CROSS_UID_BLUETOOTH_TAG_PREFIXES.any { tag.startsWith(it, ignoreCase = true) }) return true
            if (retainedUids != null && uid !in retainedUids) return false
            if (uid in warnOnlyUids) return priority == 'W' || priority == 'E' || priority == 'F'
            if (uid !in filteredSystemUids) return true
            if (tag == "NotificationListeners") return true
            if (RELEVANT_SYSTEM_TAG_PREFIXES.any(tag::startsWith)) return true
            if (tag == "PAL") return priority == 'W' || priority == 'E' || priority == 'F'
            if (tag in PROCESS_LIFECYCLE_TAGS) {
                return RELEVANT_PROCESS_NAMES.any { line.contains(it, ignoreCase = true) }
            }
            return false
        }

        /**
         * Retains crash blocks (grouped by PID/TID header) whose lines reference any relevant process,
         * avoiding leaking unrelated third-party app crashes.
         */
        internal fun filterCrashBuffer(
            rawOutput: String,
            relevantProcesses: List<String>,
            maxLines: Int = 160,
        ): String {
            if (rawOutput.isBlank()) return ""
            val lines = rawOutput.lines()
            val matchedPids = mutableSetOf<String>()
            val pidPattern = Regex("^\\d{2}-\\d{2}\\s+\\d{2}:\\d{2}:\\d{2}\\.\\d+\\s+\\S+\\s+(\\d+)\\s+\\d+\\s+")
            for (line in lines) {
                if (relevantProcesses.any { line.contains(it, ignoreCase = true) }) {
                    pidPattern.find(line)?.groupValues?.get(1)?.let(matchedPids::add)
                }
            }
            if (matchedPids.isEmpty()) return ""
            val retained = lines.filter { line ->
                val pid = pidPattern.find(line)?.groupValues?.get(1)
                (pid != null && pid in matchedPids) ||
                    relevantProcesses.any { line.contains(it, ignoreCase = true) }
            }
            return retained.takeLast(maxLines).joinToString("\n")
        }

        private fun connectionEventKind(parsed: ParsedLogLine, line: String): String? {
            val tag = parsed.tag
            return when {
                tag == "BluetoothRemoteDevices" && line.contains("aclStateChangeCallback:") -> "ACL_STATE"
                tag == "bt_shim_hci" && line.contains("disconnection from GD") -> "HCI_DISCONNECT"
                tag == "AirPodsConnectionTrace" -> "APP_CONNECTION_ACTION"
                tag == "AirPodsService" && line.contains("socket closed (bytesRead = -1)") -> "AACP_EOF"
                tag == "AirPodsService" && line.contains("Socket connected") -> "AACP_CONNECTED"
                else -> null
            }
        }
    }
}
