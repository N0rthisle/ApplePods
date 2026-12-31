package io.github.n0rthisle.applepods.keepbridge;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Application;
import android.app.BroadcastOptions;
import android.app.Instrumentation;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothStatusCodes;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanRecord;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelUuid;
import android.os.SystemClock;
import android.util.Log;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.Executor;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/**
 * Exposes ApplePods heart-rate samples to Keep as a standard Bluetooth SIG Heart Rate Profile
 * (0x180D / 0x2A37) BLE peripheral by intercepting only public Android SDK Bluetooth APIs.
 *
 * <p>No Keep internal or obfuscated classes are referenced, so Keep updates do not break the bridge.
 */
@SuppressLint("MissingPermission")
public final class KeepHeartRateModule extends XposedModule {
    private static final String TAG = "ApplePodsKeepHR";
    private static final String KEEP_PACKAGE = KeepHeartRateBridge.KEEP_PACKAGE;
    private static final long SCAN_INITIAL_EMIT_DELAY_MILLIS = 80L;
    private static final long SCAN_EMIT_INTERVAL_MILLIS = 1_000L;
    private static final long CONNECT_CALLBACK_DELAY_MILLIS = 60L;
    private static final long DISCOVER_CALLBACK_DELAY_MILLIS = 40L;
    private static final long GATT_OP_CALLBACK_DELAY_MILLIS = 20L;
    private static final long STATE_SYNC_THROTTLE_MILLIS = 500L;
    private static final long UNREACHABLE_SYNC_COOLDOWN_MILLIS = 10_000L;
    private static final long LEASE_ACQUIRE_DEBOUNCE_MILLIS = 500L;

    private final KeepHeartRateState state = new KeepHeartRateState();
    private final Object lifecycleLock = new Object();
    private final Object leaseLock = new Object();
    private final Object scanLock = new Object();
    private final IdentityHashMap<ScanCallback, List<ScanFilter>> activeScans =
            new IdentityHashMap<>();
    private final Object sessionLock = new Object();
    private final IdentityHashMap<BluetoothGatt, VirtualGattSession> openSessions =
            new IdentityHashMap<>();
    private final WeakHashMap<BluetoothGatt, BluetoothDevice> closedSessionDevices =
            new WeakHashMap<>();

    private String processName = "";
    private volatile Handler mainHandler;
    private volatile Context appContext;
    private volatile String bridgeToken;
    private volatile boolean hrmAvailabilityKnown;
    private volatile boolean hrmAvailable;
    private boolean hooksInstalled;
    private boolean receiverRegistered;
    private boolean scanEmitterScheduled;
    private boolean leaseHeld;
    private boolean pendingAcquireAfterToken;
    private String pendingAcquireReason = "keep";
    private String pendingReleaseReason = "client_idle";
    private long lastStateSyncRequestAt;
    private long lastLeaseAcquireSentAt;
    private int lastLoggedBpm = -1;
    private Method scanRecordParseFromBytes;

    private final Runnable scanEmitRunnable = new Runnable() {
        @Override
        public void run() {
            boolean keepRunning;
            synchronized (scanLock) {
                keepRunning = !activeScans.isEmpty();
                if (!keepRunning) {
                    scanEmitterScheduled = false;
                    return;
                }
            }
            emitVirtualScanResults();
            getMainHandler().postDelayed(this, SCAN_EMIT_INTERVAL_MILLIS);
        }
    };

    private final Runnable staleRunnable = new Runnable() {
        @Override
        public void run() {
            long now = SystemClock.elapsedRealtime();
            if (!state.isAdvertising(now)) {
                lastLoggedBpm = -1;
                clearLocalLeaseState();
                disconnectAllSessions("stream-timeout");
                info("ApplePods heart-rate state timed out; virtual BLE peripheral offline");
            }
        }
    };

    private final Runnable leaseRenewRunnable = new Runnable() {
        @Override
        public void run() {
            boolean shouldRenew;
            String token = bridgeToken;
            synchronized (leaseLock) {
                shouldRenew = leaseHeld;
            }
            if (!shouldRenew) {
                return;
            }
            if (!hasActiveWakeupDemand()) {
                releaseKeepLeaseNow("idle_check");
                return;
            }
            if (!state.isAdvertising(SystemClock.elapsedRealtime())) {
                clearLocalLeaseState();
                return;
            }
            if (token != null && !token.isEmpty()) {
                sendLeaseBroadcast(
                        KeepHeartRateBridge.LEASE_ACTION_RENEW,
                        "keepalive",
                        token
                );
            }
            getMainHandler().postDelayed(this, KeepHeartRateBridge.LEASE_RENEW_INTERVAL_MILLIS);
        }
    };

    private final Runnable leaseReleaseGraceRunnable = new Runnable() {
        @Override
        public void run() {
            if (hasActiveWakeupDemand()) {
                return;
            }
            String reason;
            synchronized (leaseLock) {
                reason = pendingReleaseReason;
            }
            releaseKeepLeaseNow(reason);
        }
    };

    private final BroadcastReceiver bridgeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || !KeepHeartRateBridge.ACTION_STATE.equals(intent.getAction())) {
                return;
            }
            boolean enabled = intent.getBooleanExtra(KeepHeartRateBridge.EXTRA_ENABLED, false);
            boolean streaming = intent.getBooleanExtra(KeepHeartRateBridge.EXTRA_STREAMING, false);
            int bpm = intent.getIntExtra(KeepHeartRateBridge.EXTRA_BPM, -1);
            String deviceName = intent.getStringExtra(KeepHeartRateBridge.EXTRA_DEVICE_NAME);
            int batteryLevel = intent.getIntExtra(KeepHeartRateBridge.EXTRA_BATTERY_LEVEL, -1);
            String incomingToken = intent.getStringExtra(KeepHeartRateBridge.EXTRA_BRIDGE_TOKEN);
            boolean incomingHrmAvailable = intent.getBooleanExtra(
                    KeepHeartRateBridge.EXTRA_HRM_AVAILABLE,
                    enabled
            );
            long now = SystemClock.elapsedRealtime();

            boolean becameAvailable = (!hrmAvailabilityKnown || !hrmAvailable) && incomingHrmAvailable;
            hrmAvailabilityKnown = true;
            hrmAvailable = incomingHrmAvailable;

            boolean shouldTriggerPendingAcquire = false;
            String acquireReason = null;
            if (incomingToken != null && !incomingToken.isEmpty()) {
                String previousToken = bridgeToken;
                boolean tokenChanged = !incomingToken.equals(previousToken);
                bridgeToken = incomingToken;
                synchronized (leaseLock) {
                    boolean needAcquire = pendingAcquireAfterToken
                            || (tokenChanged && leaseHeld)
                            || becameAvailable;
                    if (incomingHrmAvailable && needAcquire && hasActiveWakeupDemand()) {
                        shouldTriggerPendingAcquire = true;
                        acquireReason = pendingAcquireAfterToken
                                ? pendingAcquireReason
                                : (becameAvailable ? "hrm_available" : "token_refresh");
                        pendingAcquireAfterToken = false;
                    } else if (!incomingHrmAvailable) {
                        pendingAcquireAfterToken = false;
                    }
                }
            }

            boolean wasAdvertising = state.isAdvertising(now);
            state.update(enabled, streaming, bpm, now, deviceName, batteryLevel);
            boolean advertising = state.isAdvertising(now);
            boolean active = state.isActive(now);

            Handler handler = getMainHandler();
            handler.removeCallbacks(staleRunnable);
            if (advertising) {
                handler.postDelayed(staleRunnable, state.getStaleDelayMillis() + 250L);
            }

            if (advertising) {
                if (!wasAdvertising) {
                    info("virtual BLE HRM online name=\"" + state.getDeviceName()
                            + "\" streaming=" + streaming);
                }
                emitVirtualScanResults();
                onPeripheralOnline(active, active ? bpm : -1);
            } else {
                if (wasAdvertising || lastLoggedBpm != -1) {
                    lastLoggedBpm = -1;
                    info("virtual BLE HRM offline (enabled=" + enabled
                            + " streaming=" + streaming + ")");
                }
                if (!shouldTriggerPendingAcquire) {
                    clearLocalLeaseState();
                }
                disconnectAllSessions("stream-stopped");
            }

            if (shouldTriggerPendingAcquire && !advertising) {
                requestKeepLeaseAcquire(acquireReason != null ? acquireReason : "token_sync");
            }
        }
    };

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        processName = param.getProcessName();
        if (KEEP_PACKAGE.equals(processName)) {
            info("module loaded in " + processName
                    + ", framework=" + getFrameworkName()
                    + "(" + getFrameworkVersionCode() + "), api=" + getApiVersion());
        }
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        if (!KEEP_PACKAGE.equals(param.getPackageName())
                || !KEEP_PACKAGE.equals(processName)) {
            return;
        }
        info("onPackageLoaded package=" + param.getPackageName()
                + " first=" + param.isFirstPackage());
        installHooksIfNeeded();
        attachContextIfAvailable(resolveCurrentApplication(), "onPackageLoaded");
        if (!receiverRegistered) {
            getMainHandler().post(() -> {
                Context current = resolveCurrentApplication();
                if (current == null) {
                    warn("mainLooper callback ran but currentApplication is still null");
                } else {
                    attachContextIfAvailable(current, "mainLooper");
                }
            });
        }
    }

    private void installHooksIfNeeded() {
        synchronized (lifecycleLock) {
            if (hooksInstalled) {
                return;
            }
            hooksInstalled = true;
        }
        try {
            scanRecordParseFromBytes = ScanRecord.class.getDeclaredMethod("parseFromBytes", byte[].class);
            scanRecordParseFromBytes.setAccessible(true);
            // Install getDevice() before connectGatt() can expose a virtual session.
            hookBluetoothGatt();
            hookBluetoothDevice();
            hookBluetoothLeScanner();
            hookBluetoothManager();
            hookApplicationLifecycle();
            info("installed public Bluetooth SDK hooks for Keep virtual HRM");
        } catch (Throwable throwable) {
            synchronized (lifecycleLock) {
                hooksInstalled = false;
            }
            error("failed to install virtual BLE HRM hooks", throwable);
        }
    }

    private void hookApplicationLifecycle() {
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            attach.setAccessible(true);
            hook(attach).intercept(chain -> {
                Object result = chain.proceed();
                Object self = chain.getThisObject();
                Context arg = (Context) chain.getArg(0);
                Context candidate = self instanceof Context ? (Context) self : arg;
                attachContextIfAvailable(candidate, "Application.attach");
                return result;
            });
        } catch (Throwable throwable) {
            warn("could not hook Application.attach: " + throwable.getMessage());
        }

        try {
            Method callApplicationOnCreate = Instrumentation.class.getDeclaredMethod(
                    "callApplicationOnCreate",
                    Application.class
            );
            callApplicationOnCreate.setAccessible(true);
            hook(callApplicationOnCreate).intercept(chain -> {
                Application app = (Application) chain.getArg(0);
                if (app != null) {
                    attachContextIfAvailable(app, "Instrumentation.callApplicationOnCreate");
                }
                return chain.proceed();
            });
        } catch (Throwable throwable) {
            warn("could not hook Instrumentation.callApplicationOnCreate: "
                    + throwable.getMessage());
        }

        try {
            Method activityOnCreate = Activity.class.getDeclaredMethod("onCreate", Bundle.class);
            activityOnCreate.setAccessible(true);
            hook(activityOnCreate).intercept(chain -> {
                Object self = chain.getThisObject();
                if (self instanceof Activity) {
                    attachContextIfAvailable((Activity) self, "Activity.onCreate");
                }
                return chain.proceed();
            });
        } catch (Throwable throwable) {
            warn("could not hook Activity.onCreate: " + throwable.getMessage());
        }
    }

    private void attachContextIfAvailable(Context candidate, String source) {
        if (candidate == null) {
            return;
        }
        Context resolved = null;
        try {
            resolved = candidate.getApplicationContext();
        } catch (Throwable ignored) {
            // Base context may not be attached yet.
        }
        if (resolved == null) {
            resolved = candidate;
        }
        appContext = resolved;
        boolean justRegistered = false;
        synchronized (lifecycleLock) {
            if (!receiverRegistered) {
                try {
                    registerBridgeReceiver(resolved);
                    justRegistered = true;
                } catch (Throwable throwable) {
                    warn("deferred receiver registration from " + source + ": "
                            + throwable.getMessage());
                    return;
                }
            }
        }
        if (justRegistered) {
            String versionInfo = describeTargetPackage(resolved);
            info("virtual BLE HRM bridge ready (" + versionInfo
                    + ", mac=" + VirtualHeartRateBleSpec.DEVICE_ADDRESS
                    + ", source=" + source + ")");
            requestApplePodsStateSync();
        }
    }

    private Context resolveCurrentApplication() {
        try {
            Class<?> activityThread = Class.forName("android.app.ActivityThread");
            Method currentApplication = activityThread.getMethod("currentApplication");
            Object app = currentApplication.invoke(null);
            return app instanceof Context ? (Context) app : null;
        } catch (Throwable throwable) {
            warn("ActivityThread.currentApplication() failed: " + throwable);
            return null;
        }
    }

    private Handler getMainHandler() {
        Handler current = mainHandler;
        if (current == null) {
            current = new Handler(Looper.getMainLooper());
            mainHandler = current;
        }
        return current;
    }

    private void hookBluetoothDevice() throws Exception {
        Method getName = BluetoothDevice.class.getDeclaredMethod("getName");
        hook(getName).intercept(chain -> {
            if (isVirtualDevice(chain.getThisObject())) {
                return state.getDeviceName();
            }
            return chain.proceed();
        });

        try {
            Method getAlias = BluetoothDevice.class.getDeclaredMethod("getAlias");
            hook(getAlias).intercept(chain -> {
                if (isVirtualDevice(chain.getThisObject())) {
                    return state.getDeviceName();
                }
                return chain.proceed();
            });
        } catch (NoSuchMethodException ignored) {
            // Optional API across Android versions.
        }

        Method getType = BluetoothDevice.class.getDeclaredMethod("getType");
        hook(getType).intercept(chain -> {
            if (isVirtualDevice(chain.getThisObject())) {
                return BluetoothDevice.DEVICE_TYPE_LE;
            }
            return chain.proceed();
        });

        int hookedConnectOverloads = 0;
        for (Method method : BluetoothDevice.class.getDeclaredMethods()) {
            if (!Modifier.isPublic(method.getModifiers())
                    || !"connectGatt".equals(method.getName())
                    || !BluetoothGatt.class.equals(method.getReturnType())) {
                continue;
            }
            hook(method).intercept(chain -> {
                Object receiver = chain.getThisObject();
                if (!isVirtualDevice(receiver)) {
                    return chain.proceed();
                }
                return handleVirtualConnectGatt((BluetoothDevice) receiver, chain.getArgs());
            });
            hookedConnectOverloads++;
        }
        if (hookedConnectOverloads == 0) {
            throw new IllegalStateException("No public BluetoothDevice.connectGatt overloads found");
        }
    }

    private void hookBluetoothLeScanner() throws Exception {
        Method startScan = BluetoothLeScanner.class.getDeclaredMethod(
                "startScan",
                List.class,
                ScanSettings.class,
                ScanCallback.class
        );
        hook(startScan).intercept(chain -> {
            Object result = chain.proceed();
            @SuppressWarnings("unchecked")
            List<ScanFilter> filters = (List<ScanFilter>) chain.getArg(0);
            ScanCallback callback = (ScanCallback) chain.getArg(2);
            if (callback != null) {
                attachContextIfAvailable(resolveCurrentApplication(), "startScan");
                List<ScanFilter> copiedFilters =
                        filters == null ? null : new ArrayList<>(filters);
                synchronized (scanLock) {
                    activeScans.put(callback, copiedFilters);
                }
                boolean wakeupScan = isHeartRateWakeupScan(copiedFilters);
                info("BLE scan started (filters="
                        + (copiedFilters == null ? 0 : copiedFilters.size())
                        + ", wakeup=" + wakeupScan + ")");
                if (wakeupScan) {
                    requestKeepLeaseAcquire("scan_0x180d");
                } else {
                    requestApplePodsStateSync(false);
                }
                scheduleScanEmitter();
            }
            return result;
        });

        Method stopScan = BluetoothLeScanner.class.getDeclaredMethod(
                "stopScan",
                ScanCallback.class
        );
        hook(stopScan).intercept(chain -> {
            ScanCallback callback = (ScanCallback) chain.getArg(0);
            if (callback != null) {
                boolean empty;
                synchronized (scanLock) {
                    activeScans.remove(callback);
                    empty = activeScans.isEmpty();
                    if (empty) {
                        scanEmitterScheduled = false;
                    }
                }
                if (empty) {
                    getMainHandler().removeCallbacks(scanEmitRunnable);
                }
                scheduleLeaseReleaseIfIdle("scan_stopped");
            }
            return chain.proceed();
        });
    }

    @SuppressWarnings("deprecation")
    private void hookBluetoothGatt() throws Exception {
        Method getDevice = BluetoothGatt.class.getDeclaredMethod("getDevice");
        hook(getDevice).intercept(chain -> {
            BluetoothDevice virtualDevice = resolveVirtualGattDevice(chain.getThisObject());
            if (virtualDevice != null) {
                return virtualDevice;
            }
            return chain.proceed();
        });

        Method connect = BluetoothGatt.class.getDeclaredMethod("connect");
        hook(connect).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                session.connectRequested = true;
                info("virtual BluetoothGatt.connect() requested");
                requestKeepLeaseAcquire("gatt_connect");
                getMainHandler().postDelayed(() -> attemptConnect(session), CONNECT_CALLBACK_DELAY_MILLIS);
                return true;
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        Method disconnect = BluetoothGatt.class.getDeclaredMethod("disconnect");
        hook(disconnect).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                session.connectRequested = false;
                if (session.connected) {
                    disconnectSession(session, "client-disconnect");
                }
                scheduleLeaseReleaseIfIdle("gatt_disconnect");
                return null;
            }
            if (isClosedVirtualGatt(target)) {
                return null;
            }
            return chain.proceed();
        });

        Method close = BluetoothGatt.class.getDeclaredMethod("close");
        hook(close).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession removed;
            synchronized (sessionLock) {
                removed = openSessions.remove(target);
                if (removed != null) {
                    removed.closed = true;
                    removed.connectRequested = false;
                    removed.connected = false;
                    closedSessionDevices.put(removed.gatt, removed.device);
                }
            }
            if (removed != null || isClosedVirtualGatt(target)) {
                if (removed != null) {
                    info("virtual BluetoothGatt closed");
                    scheduleLeaseReleaseIfIdle("gatt_close");
                }
                return null;
            }
            return chain.proceed();
        });

        Method discoverServices = BluetoothGatt.class.getDeclaredMethod("discoverServices");
        hook(discoverServices).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                if (!session.connected) {
                    return false;
                }
                session.refreshMetadata(state.getDeviceName(), state.getBatteryLevel());
                getMainHandler().postDelayed(() -> {
                    if (session.closed || !session.connected) {
                        return;
                    }
                    session.servicesDiscovered = true;
                    info("virtual GATT services discovered (0x180D/0x180F/0x180A)");
                    session.dispatch(() -> session.callback.onServicesDiscovered(
                            session.gatt,
                            BluetoothGatt.GATT_SUCCESS
                    ));
                }, DISCOVER_CALLBACK_DELAY_MILLIS);
                return true;
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        Method getServices = BluetoothGatt.class.getDeclaredMethod("getServices");
        hook(getServices).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                return session.servicesDiscovered
                        ? Collections.unmodifiableList(new ArrayList<>(session.services))
                        : Collections.emptyList();
            }
            if (isClosedVirtualGatt(target)) {
                return Collections.emptyList();
            }
            return chain.proceed();
        });

        Method getService = BluetoothGatt.class.getDeclaredMethod("getService", UUID.class);
        hook(getService).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                if (!session.servicesDiscovered) {
                    return null;
                }
                UUID uuid = (UUID) chain.getArg(0);
                return session.findService(uuid);
            }
            if (isClosedVirtualGatt(target)) {
                return null;
            }
            return chain.proceed();
        });

        Method setNotification = BluetoothGatt.class.getDeclaredMethod(
                "setCharacteristicNotification",
                BluetoothGattCharacteristic.class,
                boolean.class
        );
        hook(setNotification).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                BluetoothGattCharacteristic characteristic =
                        (BluetoothGattCharacteristic) chain.getArg(0);
                boolean enable = Boolean.TRUE.equals(chain.getArg(1));
                if (!session.connected || characteristic == null) {
                    return false;
                }
                if (VirtualHeartRateBleSpec.HEART_RATE_MEASUREMENT_UUID
                        .equals(characteristic.getUuid())) {
                    session.hrNotifyEnabled = enable;
                }
                return true;
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        Method writeDescriptorLegacy = BluetoothGatt.class.getDeclaredMethod(
                "writeDescriptor",
                BluetoothGattDescriptor.class
        );
        hook(writeDescriptorLegacy).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                BluetoothGattDescriptor descriptor = (BluetoothGattDescriptor) chain.getArg(0);
                return handleVirtualWriteDescriptor(session, descriptor, null);
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        try {
            Method writeDescriptorApi33 = BluetoothGatt.class.getDeclaredMethod(
                    "writeDescriptor",
                    BluetoothGattDescriptor.class,
                    byte[].class
            );
            hook(writeDescriptorApi33).intercept(chain -> {
                Object target = chain.getThisObject();
                VirtualGattSession session = getOpenSession(target);
                if (session != null) {
                    BluetoothGattDescriptor descriptor = (BluetoothGattDescriptor) chain.getArg(0);
                    byte[] value = (byte[]) chain.getArg(1);
                    boolean ok = handleVirtualWriteDescriptor(session, descriptor, value);
                    return ok ? BluetoothStatusCodes.SUCCESS : BluetoothStatusCodes.ERROR_UNKNOWN;
                }
                if (isClosedVirtualGatt(target)) {
                    return BluetoothStatusCodes.ERROR_UNKNOWN;
                }
                return chain.proceed();
            });
        } catch (NoSuchMethodException ignored) {
            // API 33+ overload.
        }

        Method readCharacteristic = BluetoothGatt.class.getDeclaredMethod(
                "readCharacteristic",
                BluetoothGattCharacteristic.class
        );
        hook(readCharacteristic).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                BluetoothGattCharacteristic characteristic =
                        (BluetoothGattCharacteristic) chain.getArg(0);
                return handleVirtualReadCharacteristic(session, characteristic);
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        Method readDescriptor = BluetoothGatt.class.getDeclaredMethod(
                "readDescriptor",
                BluetoothGattDescriptor.class
        );
        hook(readDescriptor).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                BluetoothGattDescriptor descriptor = (BluetoothGattDescriptor) chain.getArg(0);
                if (!session.connected || descriptor == null) {
                    return false;
                }
                byte[] value = session.hrCccdEnabled
                        ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                        : BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE;
                getMainHandler().postDelayed(() -> {
                    if (session.closed || !session.connected) {
                        return;
                    }
                    session.dispatch(() -> {
                        descriptor.setValue(value);
                        session.callback.onDescriptorRead(
                                session.gatt,
                                descriptor,
                                BluetoothGatt.GATT_SUCCESS,
                                value
                        );
                    });
                }, GATT_OP_CALLBACK_DELAY_MILLIS);
                return true;
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        Method writeCharacteristicLegacy = BluetoothGatt.class.getDeclaredMethod(
                "writeCharacteristic",
                BluetoothGattCharacteristic.class
        );
        hook(writeCharacteristicLegacy).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                BluetoothGattCharacteristic characteristic =
                        (BluetoothGattCharacteristic) chain.getArg(0);
                if (!session.connected || characteristic == null) {
                    return false;
                }
                getMainHandler().postDelayed(() -> {
                    if (!session.closed && session.connected) {
                        session.dispatch(() -> session.callback.onCharacteristicWrite(
                                session.gatt,
                                characteristic,
                                BluetoothGatt.GATT_SUCCESS
                        ));
                    }
                }, GATT_OP_CALLBACK_DELAY_MILLIS);
                return true;
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        try {
            Method writeCharacteristicApi33 = BluetoothGatt.class.getDeclaredMethod(
                    "writeCharacteristic",
                    BluetoothGattCharacteristic.class,
                    byte[].class,
                    int.class
            );
            hook(writeCharacteristicApi33).intercept(chain -> {
                Object target = chain.getThisObject();
                VirtualGattSession session = getOpenSession(target);
                if (session != null) {
                    BluetoothGattCharacteristic characteristic =
                            (BluetoothGattCharacteristic) chain.getArg(0);
                    if (!session.connected || characteristic == null) {
                        return BluetoothStatusCodes.ERROR_UNKNOWN;
                    }
                    getMainHandler().postDelayed(() -> {
                        if (!session.closed && session.connected) {
                            session.dispatch(() -> session.callback.onCharacteristicWrite(
                                    session.gatt,
                                    characteristic,
                                    BluetoothGatt.GATT_SUCCESS
                            ));
                        }
                    }, GATT_OP_CALLBACK_DELAY_MILLIS);
                    return BluetoothStatusCodes.SUCCESS;
                }
                if (isClosedVirtualGatt(target)) {
                    return BluetoothStatusCodes.ERROR_UNKNOWN;
                }
                return chain.proceed();
            });
        } catch (NoSuchMethodException ignored) {
            // API 33+ overload.
        }

        Method requestMtu = BluetoothGatt.class.getDeclaredMethod("requestMtu", int.class);
        hook(requestMtu).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                if (!session.connected) {
                    return false;
                }
                int requested = (Integer) chain.getArg(0);
                int negotiated = Math.max(23, Math.min(requested, 517));
                getMainHandler().postDelayed(() -> {
                    if (!session.closed && session.connected) {
                        session.dispatch(() -> session.callback.onMtuChanged(
                                session.gatt,
                                negotiated,
                                BluetoothGatt.GATT_SUCCESS
                        ));
                    }
                }, GATT_OP_CALLBACK_DELAY_MILLIS);
                return true;
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        Method requestPriority =
                BluetoothGatt.class.getDeclaredMethod("requestConnectionPriority", int.class);
        hook(requestPriority).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                return session.connected;
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });

        Method readRemoteRssi = BluetoothGatt.class.getDeclaredMethod("readRemoteRssi");
        hook(readRemoteRssi).intercept(chain -> {
            Object target = chain.getThisObject();
            VirtualGattSession session = getOpenSession(target);
            if (session != null) {
                if (!session.connected) {
                    return false;
                }
                getMainHandler().postDelayed(() -> {
                    if (!session.closed && session.connected) {
                        session.dispatch(() -> session.callback.onReadRemoteRssi(
                                session.gatt,
                                VirtualHeartRateBleSpec.VIRTUAL_RSSI,
                                BluetoothGatt.GATT_SUCCESS
                        ));
                    }
                }, GATT_OP_CALLBACK_DELAY_MILLIS);
                return true;
            }
            if (isClosedVirtualGatt(target)) {
                return false;
            }
            return chain.proceed();
        });
    }

    private void hookBluetoothManager() throws Exception {
        Method getConnectionState = BluetoothManager.class.getDeclaredMethod(
                "getConnectionState",
                BluetoothDevice.class,
                int.class
        );
        hook(getConnectionState).intercept(chain -> {
            BluetoothDevice device = (BluetoothDevice) chain.getArg(0);
            int profile = (Integer) chain.getArg(1);
            if (profile == BluetoothProfile.GATT && isVirtualDevice(device)) {
                return hasConnectedVirtualSession()
                        ? BluetoothProfile.STATE_CONNECTED
                        : BluetoothProfile.STATE_DISCONNECTED;
            }
            return chain.proceed();
        });

        Method getConnectedDevices =
                BluetoothManager.class.getDeclaredMethod("getConnectedDevices", int.class);
        hook(getConnectedDevices).intercept(chain -> {
            Object result = chain.proceed();
            int profile = (Integer) chain.getArg(0);
            if (profile != BluetoothProfile.GATT || !hasConnectedVirtualSession()) {
                return result;
            }
            BluetoothDevice virtualDevice = getVirtualDevice();
            if (virtualDevice == null) {
                return result;
            }
            @SuppressWarnings("unchecked")
            List<BluetoothDevice> base = (List<BluetoothDevice>) result;
            List<BluetoothDevice> combined =
                    base == null ? new ArrayList<>() : new ArrayList<>(base);
            boolean alreadyPresent = false;
            for (BluetoothDevice existing : combined) {
                if (isVirtualDevice(existing)) {
                    alreadyPresent = true;
                    break;
                }
            }
            if (!alreadyPresent) {
                combined.add(virtualDevice);
            }
            return combined;
        });
    }

    private BluetoothGatt handleVirtualConnectGatt(BluetoothDevice device, List<Object> args) {
        Context callContext = null;
        BluetoothGattCallback callback = null;
        Handler callbackHandler = null;
        Executor callbackExecutor = null;
        boolean autoConnect = false;

        if (args != null) {
            for (Object arg : args) {
                if (arg instanceof Context) {
                    callContext = (Context) arg;
                } else if (arg instanceof BluetoothGattCallback) {
                    callback = (BluetoothGattCallback) arg;
                } else if (arg instanceof Handler) {
                    callbackHandler = (Handler) arg;
                } else if (arg instanceof Executor) {
                    callbackExecutor = (Executor) arg;
                } else if (arg instanceof Boolean) {
                    autoConnect = (Boolean) arg;
                } else if (arg != null && arg.getClass().getName()
                        .endsWith("BluetoothGattConnectionSettings")) {
                    autoConnect = readAutoConnectSetting(arg);
                }
            }
        }

        attachContextIfAvailable(
                callContext != null ? callContext : resolveCurrentApplication(),
                "connectGatt"
        );

        if (callback == null) {
            warn("virtual connectGatt called without callback");
            return null;
        }

        BluetoothGatt virtualGatt = allocateVirtualBluetoothGatt();
        if (virtualGatt == null) {
            return null;
        }

        VirtualGattSession session = new VirtualGattSession(
                virtualGatt,
                device,
                callback,
                autoConnect,
                callbackHandler,
                callbackExecutor,
                state.getDeviceName(),
                state.getBatteryLevel()
        );
        synchronized (sessionLock) {
            openSessions.put(virtualGatt, session);
        }

        info("virtual connectGatt created (autoConnect=" + autoConnect
                + ", advertising=" + state.isAdvertising(SystemClock.elapsedRealtime()) + ")");
        requestKeepLeaseAcquire("connect_gatt");
        getMainHandler().postDelayed(() -> attemptConnect(session), CONNECT_CALLBACK_DELAY_MILLIS);
        return virtualGatt;
    }

    private boolean readAutoConnectSetting(Object settings) {
        try {
            Method method = settings.getClass().getMethod("isAutoConnectEnabled");
            return Boolean.TRUE.equals(method.invoke(settings));
        } catch (Throwable ignored) {
            return false;
        }
    }

    private BluetoothGatt allocateVirtualBluetoothGatt() {
        try {
            // The virtual session owns the device and callbacks. Do not register a real GATT client.
            return getInvoker(Object.class.getConstructor()).newInstanceSpecial(BluetoothGatt.class);
        } catch (Throwable throwable) {
            error("failed to allocate virtual BluetoothGatt", throwable);
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private boolean handleVirtualWriteDescriptor(
            VirtualGattSession session,
            BluetoothGattDescriptor descriptor,
            byte[] explicitValue
    ) {
        if (!session.connected || descriptor == null) {
            return false;
        }
        byte[] written = explicitValue != null ? explicitValue.clone() : descriptor.getValue();
        BluetoothGattCharacteristic owner = descriptor.getCharacteristic();
        if (VirtualHeartRateBleSpec.CCCD_UUID.equals(descriptor.getUuid())
                && (owner == null
                        || VirtualHeartRateBleSpec.HEART_RATE_MEASUREMENT_UUID.equals(owner.getUuid()))) {
            boolean enabled = VirtualHeartRateBleSpec.isNotificationEnabledValue(written);
            session.hrCccdEnabled = enabled;
            if (explicitValue != null) {
                descriptor.setValue(written);
            }
            info("virtual HRM CCCD updated (notifyEnabled=" + enabled + ")");
        }

        getMainHandler().postDelayed(() -> {
            if (session.closed || !session.connected) {
                return;
            }
            session.dispatch(() -> session.callback.onDescriptorWrite(
                    session.gatt,
                    descriptor,
                    BluetoothGatt.GATT_SUCCESS
            ));
            long now = SystemClock.elapsedRealtime();
            if (session.canPushHeartRate() && state.isActive(now)) {
                pushHeartRateToSession(session, state.getBpm(now));
            }
        }, GATT_OP_CALLBACK_DELAY_MILLIS);
        return true;
    }

    @SuppressWarnings("deprecation")
    private boolean handleVirtualReadCharacteristic(
            VirtualGattSession session,
            BluetoothGattCharacteristic characteristic
    ) {
        if (!session.connected || characteristic == null) {
            return false;
        }
        UUID uuid = characteristic.getUuid();
        final byte[] payload;
        final int status;

        if (VirtualHeartRateBleSpec.HEART_RATE_MEASUREMENT_UUID.equals(uuid)) {
            long now = SystemClock.elapsedRealtime();
            if (state.isActive(now)) {
                payload = VirtualHeartRateBleSpec.encodeHeartRateMeasurement(state.getBpm(now));
                status = BluetoothGatt.GATT_SUCCESS;
            } else {
                payload = new byte[0];
                status = BluetoothGatt.GATT_FAILURE;
            }
        } else if (VirtualHeartRateBleSpec.BODY_SENSOR_LOCATION_UUID.equals(uuid)) {
            payload = new byte[] { VirtualHeartRateBleSpec.BODY_SENSOR_LOCATION_EAR_LOBE };
            status = BluetoothGatt.GATT_SUCCESS;
        } else if (VirtualHeartRateBleSpec.BATTERY_LEVEL_UUID.equals(uuid)) {
            payload = VirtualHeartRateBleSpec.encodeBatteryLevel(state.getBatteryLevel());
            status = BluetoothGatt.GATT_SUCCESS;
        } else if (VirtualHeartRateBleSpec.MANUFACTURER_NAME_UUID.equals(uuid)) {
            payload = VirtualHeartRateBleSpec.MANUFACTURER_NAME.getBytes(StandardCharsets.UTF_8);
            status = BluetoothGatt.GATT_SUCCESS;
        } else if (VirtualHeartRateBleSpec.MODEL_NUMBER_UUID.equals(uuid)) {
            payload = state.getDeviceName().getBytes(StandardCharsets.UTF_8);
            status = BluetoothGatt.GATT_SUCCESS;
        } else {
            payload = new byte[0];
            status = BluetoothGatt.GATT_READ_NOT_PERMITTED;
        }

        getMainHandler().postDelayed(() -> {
            if (session.closed || !session.connected) {
                return;
            }
            session.dispatch(() -> {
                characteristic.setValue(payload);
                session.callback.onCharacteristicRead(
                        session.gatt,
                        characteristic,
                        payload,
                        status
                );
            });
        }, GATT_OP_CALLBACK_DELAY_MILLIS);
        return true;
    }

    private void attemptConnect(VirtualGattSession session) {
        if (session.closed || !session.connectRequested || session.connected) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (!state.isAdvertising(now)) {
            return;
        }
        session.connected = true;
        session.servicesDiscovered = false;
        session.hrNotifyEnabled = false;
        session.hrCccdEnabled = false;
        info("virtual BLE HRM connected to Keep");
        session.dispatch(() -> session.callback.onConnectionStateChange(
                session.gatt,
                BluetoothGatt.GATT_SUCCESS,
                BluetoothProfile.STATE_CONNECTED
        ));
    }

    private void onPeripheralOnline(boolean hasValidBpm, int bpm) {
        List<VirtualGattSession> snapshot = snapshotOpenSessions();
        for (VirtualGattSession session : snapshot) {
            if (session.closed) {
                continue;
            }
            if (session.connectRequested && !session.connected) {
                attemptConnect(session);
            } else if (hasValidBpm && session.canPushHeartRate()) {
                pushHeartRateToSession(session, bpm);
            }
        }
    }

    @SuppressWarnings("deprecation")
    private void pushHeartRateToSession(VirtualGattSession session, int bpm) {
        if (session.closed || !session.canPushHeartRate()) {
            return;
        }
        if (bpm < KeepHeartRateState.MIN_BPM || bpm > KeepHeartRateState.MAX_BPM) {
            return;
        }
        byte[] payload = VirtualHeartRateBleSpec.encodeHeartRateMeasurement(bpm);
        session.dispatch(() -> {
            if (session.closed || !session.connected) {
                return;
            }
            session.hrMeasurementCharacteristic.setValue(payload);
            session.callback.onCharacteristicChanged(
                    session.gatt,
                    session.hrMeasurementCharacteristic,
                    payload
            );
        });
        if (bpm != lastLoggedBpm) {
            lastLoggedBpm = bpm;
            info("notified virtual BLE HRM bpm=" + bpm);
        }
    }

    private void disconnectAllSessions(String reason) {
        for (VirtualGattSession session : snapshotOpenSessions()) {
            if (session.connected) {
                session.connectRequested = false;
                disconnectSession(session, reason);
            }
        }
    }

    private void disconnectSession(VirtualGattSession session, String reason) {
        if (session.closed || !session.connected) {
            return;
        }
        session.connected = false;
        session.servicesDiscovered = false;
        session.hrNotifyEnabled = false;
        session.hrCccdEnabled = false;
        info("virtual BLE HRM disconnected (reason=" + reason + ")");
        getMainHandler().postDelayed(() -> {
            if (session.closed) {
                return;
            }
            session.dispatch(() -> session.callback.onConnectionStateChange(
                    session.gatt,
                    BluetoothGatt.GATT_SUCCESS,
                    BluetoothProfile.STATE_DISCONNECTED
            ));
        }, GATT_OP_CALLBACK_DELAY_MILLIS);
    }

    private void scheduleScanEmitter() {
        synchronized (scanLock) {
            if (scanEmitterScheduled || activeScans.isEmpty()) {
                return;
            }
            scanEmitterScheduled = true;
        }
        Handler handler = getMainHandler();
        handler.removeCallbacks(scanEmitRunnable);
        handler.postDelayed(scanEmitRunnable, SCAN_INITIAL_EMIT_DELAY_MILLIS);
    }

    private void emitVirtualScanResults() {
        long now = SystemClock.elapsedRealtime();
        if (!state.isAdvertising(now)) {
            return;
        }
        List<Map.Entry<ScanCallback, List<ScanFilter>>> targets;
        synchronized (scanLock) {
            if (activeScans.isEmpty()) {
                return;
            }
            targets = new ArrayList<>(activeScans.entrySet());
        }
        ScanResult scanResult = buildVirtualScanResult();
        if (scanResult == null) {
            return;
        }
        for (Map.Entry<ScanCallback, List<ScanFilter>> entry : targets) {
            ScanCallback callback = entry.getKey();
            List<ScanFilter> filters = entry.getValue();
            if (!matchesScanFilters(filters, scanResult)) {
                continue;
            }
            try {
                callback.onScanResult(ScanSettings.CALLBACK_TYPE_ALL_MATCHES, scanResult);
            } catch (Throwable throwable) {
                warn("virtual onScanResult callback threw: " + throwable.getMessage());
            }
        }
    }

    private boolean matchesScanFilters(List<ScanFilter> filters, ScanResult scanResult) {
        if (filters == null || filters.isEmpty()) {
            return true;
        }
        for (ScanFilter filter : filters) {
            if (filter != null && filter.matches(scanResult)) {
                return true;
            }
        }
        return false;
    }

    private ScanResult buildVirtualScanResult() {
        BluetoothDevice device = getVirtualDevice();
        if (device == null) {
            return null;
        }
        try {
            byte[] advBytes = VirtualHeartRateBleSpec.buildAdvertisementBytes(state.getDeviceName());
            ScanRecord record = (ScanRecord) scanRecordParseFromBytes.invoke(null, (Object) advBytes);
            if (record == null) {
                return null;
            }
            return new ScanResult(
                    device,
                    VirtualHeartRateBleSpec.LEGACY_CONNECTABLE_SCANNABLE_EVENT_TYPE,
                    BluetoothDevice.PHY_LE_1M,
                    ScanResult.PHY_UNUSED,
                    ScanResult.SID_NOT_PRESENT,
                    ScanResult.TX_POWER_NOT_PRESENT,
                    VirtualHeartRateBleSpec.VIRTUAL_RSSI,
                    ScanResult.PERIODIC_INTERVAL_NOT_PRESENT,
                    record,
                    SystemClock.elapsedRealtimeNanos()
            );
        } catch (Throwable throwable) {
            error("failed to build virtual ScanResult", throwable);
            return null;
        }
    }

    @SuppressWarnings("deprecation")
    private BluetoothDevice getVirtualDevice() {
        Context context = appContext;
        BluetoothAdapter adapter = null;
        if (context != null) {
            BluetoothManager manager = context.getSystemService(BluetoothManager.class);
            adapter = manager != null ? manager.getAdapter() : null;
        }
        if (adapter == null) {
            adapter = BluetoothAdapter.getDefaultAdapter();
        }
        if (adapter == null) {
            return null;
        }
        return adapter.getRemoteDevice(VirtualHeartRateBleSpec.DEVICE_ADDRESS);
    }

    private void registerBridgeReceiver(Context context) {
        if (receiverRegistered) {
            return;
        }
        IntentFilter filter = new IntentFilter(KeepHeartRateBridge.ACTION_STATE);
        context.registerReceiver(
                bridgeReceiver,
                filter,
                KeepHeartRateBridge.PERMISSION,
                getMainHandler(),
                Context.RECEIVER_EXPORTED
        );
        receiverRegistered = true;
        info("registered signature-protected ApplePods heart-rate receiver");
    }

    private void requestApplePodsStateSync() {
        requestApplePodsStateSync(false);
    }

    private void requestApplePodsStateSync(boolean force) {
        Context context = appContext;
        if (context == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        boolean neverHeardFromApplePods = (bridgeToken == null || bridgeToken.isEmpty());
        long minInterval = neverHeardFromApplePods
                ? UNREACHABLE_SYNC_COOLDOWN_MILLIS
                : STATE_SYNC_THROTTLE_MILLIS;
        if (lastStateSyncRequestAt != 0L
                && ((!force || neverHeardFromApplePods)
                        && now - lastStateSyncRequestAt < minInterval)) {
            return;
        }
        lastStateSyncRequestAt = now;
        try {
            Intent request = new Intent(KeepHeartRateBridge.ACTION_STATE_REQUEST)
                    .setPackage(KeepHeartRateBridge.APPLEPODS_PACKAGE);
            context.sendBroadcast(request);
        } catch (Throwable throwable) {
            warn("failed to request ApplePods state sync: " + throwable.getMessage());
        }
    }

    private boolean isHeartRateWakeupScan(List<ScanFilter> filters) {
        if (filters == null || filters.isEmpty()) {
            return false;
        }
        for (ScanFilter filter : filters) {
            if (filter == null) {
                continue;
            }
            ParcelUuid serviceUuid = filter.getServiceUuid();
            if (serviceUuid != null
                    && VirtualHeartRateBleSpec.HEART_RATE_SERVICE_UUID.equals(serviceUuid.getUuid())) {
                return true;
            }
            if (VirtualHeartRateBleSpec.isVirtualAddress(filter.getDeviceAddress())) {
                return true;
            }
        }
        return false;
    }

    private boolean hasActiveWakeupDemand() {
        synchronized (scanLock) {
            for (List<ScanFilter> filters : activeScans.values()) {
                if (isHeartRateWakeupScan(filters)) {
                    return true;
                }
            }
        }
        synchronized (sessionLock) {
            for (VirtualGattSession session : openSessions.values()) {
                if (!session.closed && (session.connected || session.connectRequested)) {
                    return true;
                }
            }
        }
        return false;
    }

    private void requestKeepLeaseAcquire(String reason) {
        Handler handler = getMainHandler();
        handler.removeCallbacks(leaseReleaseGraceRunnable);
        String token = bridgeToken;
        if (token == null || token.isEmpty()) {
            synchronized (leaseLock) {
                pendingAcquireAfterToken = true;
                pendingAcquireReason = reason;
            }
            requestApplePodsStateSync(false);
            return;
        }
        if (hrmAvailabilityKnown && !hrmAvailable) {
            // ApplePods already reported that no HRM-capable AirPods are currently connected.
            // Do not send wakeups or run renew timers; ApplePods will push hrmAvailable=true
            // once AirPods reconnect.
            return;
        }
        long now = SystemClock.elapsedRealtime();
        boolean sendNow;
        synchronized (leaseLock) {
            boolean wasHeld = leaseHeld;
            leaseHeld = true;
            pendingAcquireAfterToken = false;
            sendNow = !wasHeld || (now - lastLeaseAcquireSentAt >= LEASE_ACQUIRE_DEBOUNCE_MILLIS);
            if (sendNow) {
                lastLeaseAcquireSentAt = now;
            }
        }
        if (sendNow) {
            sendLeaseBroadcast(KeepHeartRateBridge.LEASE_ACTION_ACQUIRE, reason, token);
        }
        handler.removeCallbacks(leaseRenewRunnable);
        handler.postDelayed(leaseRenewRunnable, KeepHeartRateBridge.LEASE_RENEW_INTERVAL_MILLIS);
    }

    private void scheduleLeaseReleaseIfIdle(String reason) {
        if (hasActiveWakeupDemand()) {
            return;
        }
        boolean activeLease;
        synchronized (leaseLock) {
            activeLease = leaseHeld || pendingAcquireAfterToken;
            pendingReleaseReason = reason;
        }
        if (!activeLease) {
            return;
        }
        Handler handler = getMainHandler();
        handler.removeCallbacks(leaseReleaseGraceRunnable);
        handler.postDelayed(
                leaseReleaseGraceRunnable,
                KeepHeartRateBridge.LEASE_RELEASE_GRACE_MILLIS
        );
    }

    private void releaseKeepLeaseNow(String reason) {
        Handler handler = getMainHandler();
        handler.removeCallbacks(leaseRenewRunnable);
        handler.removeCallbacks(leaseReleaseGraceRunnable);
        boolean wasHeld;
        synchronized (leaseLock) {
            wasHeld = leaseHeld;
            leaseHeld = false;
            pendingAcquireAfterToken = false;
        }
        String token = bridgeToken;
        if (wasHeld && token != null && !token.isEmpty()) {
            sendLeaseBroadcast(KeepHeartRateBridge.LEASE_ACTION_RELEASE, reason, token);
        }
    }

    private void clearLocalLeaseState() {
        Handler handler = getMainHandler();
        handler.removeCallbacks(leaseRenewRunnable);
        handler.removeCallbacks(leaseReleaseGraceRunnable);
        synchronized (leaseLock) {
            leaseHeld = false;
            pendingAcquireAfterToken = false;
        }
    }

    private void sendLeaseBroadcast(String leaseAction, String reason, String token) {
        Context context = appContext;
        if (context == null || token == null || token.isEmpty()) {
            return;
        }
        try {
            Intent intent = new Intent(KeepHeartRateBridge.ACTION_HEART_RATE_LEASE)
                    .setPackage(KeepHeartRateBridge.APPLEPODS_PACKAGE)
                    .putExtra(KeepHeartRateBridge.EXTRA_BRIDGE_TOKEN, token)
                    .putExtra(KeepHeartRateBridge.EXTRA_LEASE_ACTION, leaseAction)
                    .putExtra(KeepHeartRateBridge.EXTRA_LEASE_REASON, reason);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                BroadcastOptions options = BroadcastOptions.makeBasic();
                options.setShareIdentityEnabled(true);
                context.sendBroadcast(intent, null, options.toBundle());
            } else {
                context.sendBroadcast(intent);
            }
        } catch (Throwable throwable) {
            warn("failed to send Keep lease broadcast (" + leaseAction + "): "
                    + throwable.getMessage());
        }
    }

    private String describeTargetPackage(Context context) {
        try {
            PackageInfo pkgInfo = context.getPackageManager().getPackageInfo(KEEP_PACKAGE, 0);
            return "versionName=" + pkgInfo.versionName
                    + " versionCode=" + pkgInfo.getLongVersionCode();
        } catch (Throwable ignored) {
            return "version=unknown";
        }
    }

    private boolean isVirtualDevice(Object candidate) {
        return candidate instanceof BluetoothDevice
                && VirtualHeartRateBleSpec.isVirtualAddress(((BluetoothDevice) candidate).getAddress());
    }

    private VirtualGattSession getOpenSession(Object gatt) {
        if (!(gatt instanceof BluetoothGatt)) {
            return null;
        }
        synchronized (sessionLock) {
            return openSessions.get(gatt);
        }
    }

    private boolean isClosedVirtualGatt(Object gatt) {
        if (!(gatt instanceof BluetoothGatt)) {
            return false;
        }
        synchronized (sessionLock) {
            return closedSessionDevices.containsKey(gatt);
        }
    }

    private BluetoothDevice resolveVirtualGattDevice(Object gatt) {
        if (!(gatt instanceof BluetoothGatt)) {
            return null;
        }
        synchronized (sessionLock) {
            VirtualGattSession session = openSessions.get(gatt);
            if (session != null) {
                return session.device;
            }
            return closedSessionDevices.get(gatt);
        }
    }

    private boolean hasConnectedVirtualSession() {
        synchronized (sessionLock) {
            for (VirtualGattSession session : openSessions.values()) {
                if (!session.closed && session.connected) {
                    return true;
                }
            }
        }
        return false;
    }

    private List<VirtualGattSession> snapshotOpenSessions() {
        synchronized (sessionLock) {
            return new ArrayList<>(openSessions.values());
        }
    }

    private void info(String message) {
        Log.i(TAG, message);
        log(Log.INFO, TAG, message);
    }

    private void warn(String message) {
        Log.w(TAG, message);
        log(Log.WARN, TAG, message);
    }

    private void error(String message, Throwable throwable) {
        String full = message + ": " + Log.getStackTraceString(throwable);
        Log.e(TAG, full);
        log(Log.ERROR, TAG, full);
    }

    private final class VirtualGattSession {
        final BluetoothGatt gatt;
        final BluetoothDevice device;
        final BluetoothGattCallback callback;
        final boolean autoConnect;
        final Handler handler;
        final Executor executor;
        final List<BluetoothGattService> services;
        final BluetoothGattCharacteristic hrMeasurementCharacteristic;
        final BluetoothGattCharacteristic batteryLevelCharacteristic;
        final BluetoothGattCharacteristic modelNumberCharacteristic;

        volatile boolean connectRequested = true;
        volatile boolean connected;
        volatile boolean servicesDiscovered;
        volatile boolean hrNotifyEnabled;
        volatile boolean hrCccdEnabled;
        volatile boolean closed;

        @SuppressWarnings("deprecation")
        VirtualGattSession(
                BluetoothGatt gatt,
                BluetoothDevice device,
                BluetoothGattCallback callback,
                boolean autoConnect,
                Handler handler,
                Executor executor,
                String deviceName,
                int batteryLevel
        ) {
            this.gatt = gatt;
            this.device = device;
            this.callback = callback;
            this.autoConnect = autoConnect;
            this.handler = handler;
            this.executor = executor;

            // Heart Rate Service (0x180D):
            // Keep checks (characteristic.getProperties() & 1) to select UINT16 vs UINT8, so
            // PROPERTY_NOTIFY (0x10) must NOT set bit 0 (PROPERTY_BROADCAST).
            BluetoothGattService hrService = new BluetoothGattService(
                    VirtualHeartRateBleSpec.HEART_RATE_SERVICE_UUID,
                    BluetoothGattService.SERVICE_TYPE_PRIMARY
            );
            hrMeasurementCharacteristic = new BluetoothGattCharacteristic(
                    VirtualHeartRateBleSpec.HEART_RATE_MEASUREMENT_UUID,
                    BluetoothGattCharacteristic.PROPERTY_NOTIFY,
                    0
            );
            BluetoothGattDescriptor cccd = new BluetoothGattDescriptor(
                    VirtualHeartRateBleSpec.CCCD_UUID,
                    BluetoothGattDescriptor.PERMISSION_READ
                            | BluetoothGattDescriptor.PERMISSION_WRITE
            );
            cccd.setValue(BluetoothGattDescriptor.DISABLE_NOTIFICATION_VALUE);
            hrMeasurementCharacteristic.addDescriptor(cccd);
            hrService.addCharacteristic(hrMeasurementCharacteristic);

            BluetoothGattCharacteristic sensorLocation = new BluetoothGattCharacteristic(
                    VirtualHeartRateBleSpec.BODY_SENSOR_LOCATION_UUID,
                    BluetoothGattCharacteristic.PROPERTY_READ,
                    BluetoothGattCharacteristic.PERMISSION_READ
            );
            sensorLocation.setValue(
                    new byte[] { VirtualHeartRateBleSpec.BODY_SENSOR_LOCATION_EAR_LOBE }
            );
            hrService.addCharacteristic(sensorLocation);

            // Battery Service (0x180F)
            BluetoothGattService batteryService = new BluetoothGattService(
                    VirtualHeartRateBleSpec.BATTERY_SERVICE_UUID,
                    BluetoothGattService.SERVICE_TYPE_PRIMARY
            );
            batteryLevelCharacteristic = new BluetoothGattCharacteristic(
                    VirtualHeartRateBleSpec.BATTERY_LEVEL_UUID,
                    BluetoothGattCharacteristic.PROPERTY_READ,
                    BluetoothGattCharacteristic.PERMISSION_READ
            );
            batteryLevelCharacteristic.setValue(
                    VirtualHeartRateBleSpec.encodeBatteryLevel(batteryLevel)
            );
            batteryService.addCharacteristic(batteryLevelCharacteristic);

            // Device Information Service (0x180A)
            BluetoothGattService deviceInfoService = new BluetoothGattService(
                    VirtualHeartRateBleSpec.DEVICE_INFO_SERVICE_UUID,
                    BluetoothGattService.SERVICE_TYPE_PRIMARY
            );
            BluetoothGattCharacteristic manufacturer = new BluetoothGattCharacteristic(
                    VirtualHeartRateBleSpec.MANUFACTURER_NAME_UUID,
                    BluetoothGattCharacteristic.PROPERTY_READ,
                    BluetoothGattCharacteristic.PERMISSION_READ
            );
            manufacturer.setValue(
                    VirtualHeartRateBleSpec.MANUFACTURER_NAME.getBytes(StandardCharsets.UTF_8)
            );
            deviceInfoService.addCharacteristic(manufacturer);

            modelNumberCharacteristic = new BluetoothGattCharacteristic(
                    VirtualHeartRateBleSpec.MODEL_NUMBER_UUID,
                    BluetoothGattCharacteristic.PROPERTY_READ,
                    BluetoothGattCharacteristic.PERMISSION_READ
            );
            modelNumberCharacteristic.setValue(
                    VirtualHeartRateBleSpec.sanitizeDeviceName(deviceName)
                            .getBytes(StandardCharsets.UTF_8)
            );
            deviceInfoService.addCharacteristic(modelNumberCharacteristic);

            List<BluetoothGattService> built = new ArrayList<>(3);
            built.add(hrService);
            built.add(batteryService);
            built.add(deviceInfoService);
            this.services = Collections.unmodifiableList(built);
        }

        @SuppressWarnings("deprecation")
        void refreshMetadata(String deviceName, int batteryLevel) {
            batteryLevelCharacteristic.setValue(
                    VirtualHeartRateBleSpec.encodeBatteryLevel(batteryLevel)
            );
            modelNumberCharacteristic.setValue(
                    VirtualHeartRateBleSpec.sanitizeDeviceName(deviceName)
                            .getBytes(StandardCharsets.UTF_8)
            );
        }

        BluetoothGattService findService(UUID uuid) {
            if (uuid == null) {
                return null;
            }
            for (BluetoothGattService service : services) {
                if (uuid.equals(service.getUuid())) {
                    return service;
                }
            }
            return null;
        }

        boolean canPushHeartRate() {
            return connected && (hrCccdEnabled || hrNotifyEnabled);
        }

        void dispatch(Runnable action) {
            Runnable safe = () -> {
                try {
                    action.run();
                } catch (Throwable throwable) {
                    warn("virtual BluetoothGattCallback threw: " + throwable.getMessage());
                }
            };
            if (executor != null) {
                executor.execute(safe);
            } else if (handler != null) {
                handler.post(safe);
            } else {
                getMainHandler().post(safe);
            }
        }
    }
}
