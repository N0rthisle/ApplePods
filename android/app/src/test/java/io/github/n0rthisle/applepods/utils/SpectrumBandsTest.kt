/* Copyright (C) 2026 N0rthisle
 * SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import java.io.DataInputStream
import org.junit.Assert.*
import org.junit.Test

class SpectrumBandsTest {
    @Test fun onlyAcceptsFramedDisplayLevels() {
        val frame = SpectrumFrame()
        val bands = FloatArray(SPECTRUM_BARS) { it.toFloat() / (SPECTRUM_BARS - 1) }
        val bytes = frame.encode(bands)
        assertEquals(70, bytes.size)
        assertArrayEquals(bands, frame.read(DataInputStream(bytes.inputStream())), 0.002f)
        assertNull(frame.read(DataInputStream("denied".byteInputStream())))
    }

    @Test fun ignoresDcAndNyquistAndFallsBackToSilence() {
        val fft = ByteArray(1024)
        val bands = SpectrumBands(fft.size)
        fft[0] = 100
        fft[1] = -128
        assertTrue(bands.update(fft).all { it == 0f })
        fft[2] = -128
        fft[3] = 127
        val peak = bands.update(fft)
        assertTrue(peak.first() > 0.6f)
        fft.fill(0)
        val decay = bands.update(fft)
        assertTrue(decay.first() > 0 && decay.first() < peak.first())
        repeat(20) { bands.update(fft) }
        assertTrue(bands.update(fft).all { it < 0.001f })
    }

    @Test fun frequencyIncreasesFromLeftToRight() {
        for (size in listOf(128, 256, 512, 1024)) {
            fun peak(bin: Int): Int {
                val fft = ByteArray(size)
                fft[2 * bin + 1] = -110
                val levels = SpectrumBands(size).update(fft)
                assertEquals(66, levels.size)
                assertTrue(levels.all { it in 0f..1f })
                return levels.indices.maxBy { levels[it] }
            }
            assertTrue(peak(1) < peak(size / 16))
            assertTrue(peak(size / 16) < peak(size / 2 - 1))
        }
    }
}
