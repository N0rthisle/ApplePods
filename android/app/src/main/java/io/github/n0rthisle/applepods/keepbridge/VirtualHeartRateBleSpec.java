package io.github.n0rthisle.applepods.keepbridge;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.UUID;

/**
 * Pure-Java Bluetooth SIG Heart Rate Profile (HRP) constants and payload encoders for the
 * virtual BLE heart-rate monitor exposed to Keep.
 */
public final class VirtualHeartRateBleSpec {
    public static final String DEVICE_ADDRESS = "02:00:00:00:00:01";
    public static final String DEFAULT_DEVICE_NAME = "AirPods Pro";
    public static final String MANUFACTURER_NAME = "Apple Inc.";

    public static final UUID HEART_RATE_SERVICE_UUID =
            UUID.fromString("0000180d-0000-1000-8000-00805f9b34fb");
    public static final UUID HEART_RATE_MEASUREMENT_UUID =
            UUID.fromString("00002a37-0000-1000-8000-00805f9b34fb");
    public static final UUID BODY_SENSOR_LOCATION_UUID =
            UUID.fromString("00002a38-0000-1000-8000-00805f9b34fb");
    public static final UUID CCCD_UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    public static final UUID BATTERY_SERVICE_UUID =
            UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb");
    public static final UUID BATTERY_LEVEL_UUID =
            UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb");

    public static final UUID DEVICE_INFO_SERVICE_UUID =
            UUID.fromString("0000180a-0000-1000-8000-00805f9b34fb");
    public static final UUID MANUFACTURER_NAME_UUID =
            UUID.fromString("00002a29-0000-1000-8000-00805f9b34fb");
    public static final UUID MODEL_NUMBER_UUID =
            UUID.fromString("00002a24-0000-1000-8000-00805f9b34fb");

    public static final int VIRTUAL_RSSI = -52;
    /** Connectable (0x01) | Scannable (0x02) | Legacy (0x10) advertising event type. */
    public static final int LEGACY_CONNECTABLE_SCANNABLE_EVENT_TYPE = 0x13;
    public static final byte BODY_SENSOR_LOCATION_EAR_LOBE = 0x05;

    /** Flags byte: UINT8 BPM (bit 0 = 0), Sensor Contact supported & detected (bits 1-2 = 0b11). */
    public static final byte HEART_RATE_FLAGS_UINT8_CONTACT_DETECTED = 0x06;

    static final int MAX_LEGACY_ADV_BYTES = 31;
    private static final int AD_TYPE_FLAGS = 0x01;
    private static final int AD_TYPE_COMPLETE_16BIT_UUIDS = 0x03;
    private static final int AD_TYPE_SHORTENED_LOCAL_NAME = 0x08;
    private static final int AD_TYPE_COMPLETE_LOCAL_NAME = 0x09;
    private static final int AD_TYPE_APPEARANCE = 0x19;

    private static final byte[] CCCD_ENABLE_NOTIFICATION = new byte[] { 0x01, 0x00 };
    private static final byte[] CCCD_ENABLE_INDICATION = new byte[] { 0x02, 0x00 };

    private VirtualHeartRateBleSpec() {
    }

    public static boolean isVirtualAddress(String address) {
        return address != null && DEVICE_ADDRESS.equalsIgnoreCase(address.trim());
    }

    public static String sanitizeDeviceName(String rawName) {
        if (rawName == null) {
            return DEFAULT_DEVICE_NAME;
        }
        String trimmed = rawName.trim();
        return trimmed.isEmpty() ? DEFAULT_DEVICE_NAME : trimmed;
    }

    /**
     * Builds a Bluetooth SIG compliant legacy BLE advertisement packet (<= 31 bytes) advertising
     * Heart Rate Service (0x180D), Heart Rate Sensor appearance (0x0340), and local device name.
     */
    public static byte[] buildAdvertisementBytes(String rawName) {
        String name = sanitizeDeviceName(rawName);
        ByteArrayOutputStream out = new ByteArrayOutputStream(MAX_LEGACY_ADV_BYTES);

        // Flags: LE General Discoverable Mode + BR/EDR Not Supported (3 bytes)
        out.write(2);
        out.write(AD_TYPE_FLAGS);
        out.write(0x06);

        // Complete List of 16-bit Service Class UUIDs: 0x180D little-endian (4 bytes)
        out.write(3);
        out.write(AD_TYPE_COMPLETE_16BIT_UUIDS);
        out.write(0x0D);
        out.write(0x18);

        // Appearance: Generic Heart Rate Sensor 0x0340 little-endian (4 bytes)
        out.write(3);
        out.write(AD_TYPE_APPEARANCE);
        out.write(0x40);
        out.write(0x03);

        // Local Name fits in the remaining budget (31 - 11 - 2 = 18 bytes)
        int maxNameBytes = MAX_LEGACY_ADV_BYTES - out.size() - 2;
        byte[] fullNameBytes = name.getBytes(StandardCharsets.UTF_8);
        if (fullNameBytes.length <= maxNameBytes) {
            out.write(1 + fullNameBytes.length);
            out.write(AD_TYPE_COMPLETE_LOCAL_NAME);
            out.write(fullNameBytes, 0, fullNameBytes.length);
        } else {
            byte[] truncated = truncateUtf8(name, maxNameBytes);
            if (truncated.length > 0) {
                out.write(1 + truncated.length);
                out.write(AD_TYPE_SHORTENED_LOCAL_NAME);
                out.write(truncated, 0, truncated.length);
            }
        }
        return out.toByteArray();
    }

    /** Encodes one Heart Rate Measurement (0x2A37) payload in UINT8 format. */
    public static byte[] encodeHeartRateMeasurement(int bpm) {
        if (bpm < KeepHeartRateState.MIN_BPM || bpm > KeepHeartRateState.MAX_BPM) {
            throw new IllegalArgumentException("BPM out of supported range: " + bpm);
        }
        return new byte[] {
                HEART_RATE_FLAGS_UINT8_CONTACT_DETECTED,
                (byte) (bpm & 0xFF)
        };
    }

    /** Encodes Battery Level (0x2A19) clamped to 0..100, defaulting to 100 when unknown. */
    public static byte[] encodeBatteryLevel(int batteryLevel) {
        int clamped = (batteryLevel < 0) ? 100 : Math.min(batteryLevel, 100);
        return new byte[] { (byte) (clamped & 0xFF) };
    }

    public static boolean isNotificationEnabledValue(byte[] value) {
        return Arrays.equals(CCCD_ENABLE_NOTIFICATION, value)
                || Arrays.equals(CCCD_ENABLE_INDICATION, value);
    }

    private static byte[] truncateUtf8(String text, int maxBytes) {
        if (maxBytes <= 0 || text.isEmpty()) {
            return new byte[0];
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream(maxBytes);
        int i = 0;
        while (i < text.length()) {
            int codePoint = text.codePointAt(i);
            byte[] encoded = new String(Character.toChars(codePoint))
                    .getBytes(StandardCharsets.UTF_8);
            if (out.size() + encoded.length > maxBytes) {
                break;
            }
            out.write(encoded, 0, encoded.length);
            i += Character.charCount(codePoint);
        }
        return out.toByteArray();
    }
}
