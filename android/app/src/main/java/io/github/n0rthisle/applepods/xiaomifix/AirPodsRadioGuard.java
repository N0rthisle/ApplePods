package io.github.n0rthisle.applepods.xiaomifix;

import android.bluetooth.BluetoothProfile;

import java.util.HashMap;
import java.util.Map;

/** Scan activity keeps the guard open, but only a device event can start reconnect protection. */
final class AirPodsRadioGuard {
    static final long WINDOW_MS = 180_000L;
    private volatile long expiresAt;
    private record Signal(int state, long until) {}
    private final Map<String, Signal> signals = new HashMap<>();

    void markActivity(long now) {
        expiresAt = now + WINDOW_MS;
    }

    boolean active(long now) {
        return now < expiresAt;
    }

    long expiresAt() {
        return expiresAt;
    }

    synchronized void onProfileState(String address, int state, long now) {
        switch (state) {
            case BluetoothProfile.STATE_DISCONNECTED, BluetoothProfile.STATE_CONNECTING,
                    BluetoothProfile.STATE_CONNECTED -> signals.put(address, new Signal(state, now + WINDOW_MS));
            case BluetoothProfile.STATE_DISCONNECTING -> signals.remove(address);
        }
    }

    synchronized boolean hasProfileEvidence(long now, boolean profilesReady) {
        signals.values().removeIf(signal -> now >= signal.until());
        for (Signal signal : signals.values()) {
            // A confirmed disconnect retains the reconnect window. Live proxies supersede
            // connected/connecting events once both audio profiles are available.
            if (signal.state() == BluetoothProfile.STATE_DISCONNECTED || !profilesReady) return true;
        }
        return false;
    }
}
