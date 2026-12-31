/*
 * Copyright (C) 2026 ApplePods contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package android.util;

/** Host-side logging substitute for protocol tests; excluded from application sources. */
public final class Log {
    private Log() {}

    public static int d(String tag, String message) {
        return 0;
    }

    public static int i(String tag, String message) {
        return 0;
    }

    public static int w(String tag, String message) {
        return 0;
    }

    public static int w(String tag, String message, Throwable error) {
        return 0;
    }

    public static int e(String tag, String message) {
        return 0;
    }

    public static int println(int priority, String tag, String msg) {
        return 0;
    }

    public static String getStackTraceString(Throwable tr) {
        return tr == null ? "" : tr.toString();
    }
}
