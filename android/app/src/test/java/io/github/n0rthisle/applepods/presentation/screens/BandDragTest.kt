/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.presentation.screens

import io.github.n0rthisle.applepods.data.CustomEq
import org.junit.Assert.assertEquals
import org.junit.Test

class BandDragTest {
    @Test fun sendsOnlyChangedStepsAndFlushesWhenReturningToStart() {
        val eq = CustomEq(2, 55, 60, 40)
        val writes = mutableListOf<CustomEq>()
        val drag = BandDrag(1, eq)
        for (level in listOf(60f, 60.2f, 62.9f, 63.1f, 100f, 0f, 60f, 60f)) {
            drag.level = level
            drag.submit { low, mid, high -> writes.add(CustomEq(2, low, mid, high)) }
        }
        assertEquals(listOf(63, 100, 0, 60).map { eq.copy(mid = it) }, writes)
    }

    @Test fun eachBandLeavesOtherValuesIntact() {
        val eq = CustomEq(2, 20, 40, 60)
        val writes = mutableListOf<CustomEq>()
        repeat(3) { index ->
            val drag = BandDrag(index, eq)
            drag.level = 50f
            drag.submit { low, mid, high -> writes.add(CustomEq(2, low, mid, high)) }
        }
        assertEquals(listOf(eq.copy(low = 50), eq.copy(mid = 50), eq.copy(high = 50)), writes)
    }
}
