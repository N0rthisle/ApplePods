/* Copyright (C) 2026 N0rthisle; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import org.junit.Assert.assertEquals
import org.junit.Test

class RuntimeEnvironmentTest {
    @Test fun modelIncludesBrandOnlyOnce() {
        assertEquals("Xiaomi 25128PNA1C", deviceModel("Xiaomi", "25128PNA1C"))
        assertEquals("Redmi K80", deviceModel("REDMI", "Redmi K80"))
        assertEquals("Pixel 9", deviceModel("unknown", "Pixel 9"))
    }

    @Test fun hyperOsRetainsFullBuildAndFallsBackToDisplayOnOtherSystems() {
        assertEquals("HyperOS 3.0.307.6.WPACNXM", systemVersion("Xiaomi", "OS3.0.307.6.WPACNXM", "build"))
        assertEquals("HyperOS 2.0.1", systemVersion("Xiaomi", "123", "OS2.0.1"))
        assertEquals("build", systemVersion("Google", "OS3.0", "build"))
        assertEquals("custom", systemVersion("Xiaomi", "123", "custom"))
    }
}
