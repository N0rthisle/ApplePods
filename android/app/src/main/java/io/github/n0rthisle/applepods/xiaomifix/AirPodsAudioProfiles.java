package io.github.n0rthisle.applepods.xiaomifix;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.Set;
import java.util.function.Supplier;

/** Binds A2DP and HFP only during an AirPods guard window. Never waits for a proxy in a hook. */
final class AirPodsAudioProfiles {
    private static final int[] ACTIVE = {
            BluetoothProfile.STATE_CONNECTED, BluetoothProfile.STATE_CONNECTING
    };
    private final AirPodsRadioGuard guard;
    private final Supplier<Context> application;
    private volatile Session session;

    AirPodsAudioProfiles(AirPodsRadioGuard guard, Supplier<Context> application) {
        this.guard = guard;
        this.application = application;
    }

    static boolean canQuery(Context context) {
        return context != null && context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static BluetoothAdapter enabledAdapter(Context context) {
        if (!canQuery(context)) return null;
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        return adapter != null && adapter.isEnabled() ? adapter : null;
    }

    synchronized void watch() {
        if (session != null || Looper.getMainLooper() == null) return;
        Session next = new Session();
        session = next;
        if (!next.main.post(next::open)) session = null;
    }

    boolean shouldProtect(Set<String> addresses) {
        try {
            BluetoothAdapter adapter = enabledAdapter(application.get());
            if (adapter == null) return false;
            if (addresses.isEmpty()) {
                // Global profile state is useful only before a target address is known.
                return isActive(adapter.getProfileConnectionState(BluetoothProfile.A2DP))
                        || isActive(adapter.getProfileConnectionState(BluetoothProfile.HEADSET));
            }
            watch();
            Session current = session;
            BluetoothProfile music = current == null ? null : current.a2dp;
            BluetoothProfile calls = current == null ? null : current.headset;
            boolean ready = music != null && calls != null;
            return guard.hasProfileEvidence(SystemClock.uptimeMillis(), ready)
                    || matches(music, addresses) || matches(calls, addresses);
        } catch (SecurityException denied) {
            return false;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean isActive(int state) {
        return state == BluetoothProfile.STATE_CONNECTED || state == BluetoothProfile.STATE_CONNECTING;
    }

    private static boolean matches(BluetoothProfile proxy, Set<String> addresses) {
        if (proxy == null) return false;
        try {
            for (BluetoothDevice device : proxy.getDevicesMatchingConnectionStates(ACTIVE)) {
                if (addresses.contains(device.getAddress())) return true;
            }
        } catch (RuntimeException unavailable) {
            // One unavailable profile must not prevent checking the other.
        }
        return false;
    }

    // One listener per window so late callbacks cannot replace a newer session's proxies.
    private final class Session implements BluetoothProfile.ServiceListener {
        final Handler main = new Handler(Looper.getMainLooper());
        BluetoothAdapter adapter;
        volatile BluetoothProfile a2dp;
        volatile BluetoothProfile headset;
        BluetoothProfile boundA2dp;
        BluetoothProfile boundHeadset;

        void open() {
            try {
                Context context = application.get();
                adapter = enabledAdapter(context);
                if (adapter != null && guard.active(SystemClock.uptimeMillis())) {
                    boolean music = request(context, BluetoothProfile.A2DP);
                    boolean calls = request(context, BluetoothProfile.HEADSET);
                    if (music || calls) {
                        releaseWhenIdle();
                        return;
                    }
                }
            } catch (RuntimeException unavailable) {
                // The host context or Bluetooth service may not be ready yet.
            }
            release();
        }

        boolean request(Context context, int profile) {
            try {
                return adapter.getProfileProxy(context, this, profile);
            } catch (RuntimeException unavailable) {
                return false;
            }
        }

        @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (session != this) {
                close(profile, proxy);
            } else if (profile == BluetoothProfile.A2DP) {
                a2dp = boundA2dp = proxy;
            } else if (profile == BluetoothProfile.HEADSET) {
                headset = boundHeadset = proxy;
            }
        }

        @Override public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.A2DP) a2dp = null;
            if (profile == BluetoothProfile.HEADSET) headset = null;
        }

        void releaseWhenIdle() {
            long deadline = guard.expiresAt();
            if (SystemClock.uptimeMillis() < deadline) {
                main.postAtTime(this::releaseWhenIdle, deadline);
            } else {
                release();
            }
        }

        void release() {
            session = null;
            close(BluetoothProfile.A2DP, boundA2dp);
            close(BluetoothProfile.HEADSET, boundHeadset);
        }

        void close(int profile, BluetoothProfile proxy) {
            if (proxy == null) return;
            try {
                adapter.closeProfileProxy(profile, proxy);
            } catch (RuntimeException unavailable) {
                // The Bluetooth service may already have stopped.
            }
        }
    }
}
