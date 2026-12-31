/* Copyright (C) 2026 ApplePods contributors; SPDX-License-Identifier: GPL-3.0-or-later */
package io.github.n0rthisle.applepods.utils

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RootSpatialAudioControllerTest {
    @Test
    fun `capability cache survives settings recreation and invalidates after system change`() {
        val memory = MemoryPreferences()
        val original = SpatialAudioPreferences(memory.instance, "system-a")
        original.saveCapability(SpatialAudioRootState(true, true))
        original.setEnabled(true)

        val restored = SpatialAudioPreferences(memory.instance, "system-a")
        assertTrue(restored.enabled)
        assertTrue(restored.capability.checked)
        assertTrue(restored.asRootState().supported)
        assertTrue(restored.asRootState().helperAvailable)
        assertFalse(SpatialAudioPreferences(memory.instance, "system-b").capability.checked)
        assertFalse(SpatialAudioPreferences(memory.instance, "system-b").asRootState().supported)
    }

    @Test
    fun `disabled gate prevents saved head tracking from becoming effective but retains selection`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        assertFalse(preferences.enabled)
        memory.values[SpatialAudioMode.PREFERENCE_KEY] = "head_tracked"
        assertTrue(preferences.enabled) // Existing installations retain their selected mode.
        preferences.saveCapability(SpatialAudioRootState(true, true))
        preferences.setEnabled(false)

        assertEquals(SpatialAudioMode.OFF, SpatialAudioMode.fromPreferences(memory.instance))
        assertEquals(SpatialAudioMode.HEAD_TRACKED, SpatialAudioMode.preferredFromPreferences(memory.instance))
        assertFalse(preferences.asRootState().supported)
        assertFalse(preferences.asRootState().helperAvailable)
        assertTrue(preferences.capability.helperAvailable)
    }

    @Test
    fun `disable takes effect before the system replies and reports shutdown failures without losing the mode`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        memory.values[SpatialAudioMode.PREFERENCE_KEY] = "fixed"
        memory.values[SpatialAudioPreferences.MODE_ERROR_KEY] = "old error"

        preferences.setEnabled(false)
        assertFalse(preferences.enabled)
        assertFalse(memory.values.containsKey(SpatialAudioPreferences.MODE_ERROR_KEY))
        assertEquals(SpatialAudioMode.OFF, SpatialAudioMode.fromPreferences(memory.instance))

        preferences.recordShutdownResult(SpatialAudioRootState(false, false, error = "denied"))
        assertEquals("denied", memory.values[SpatialAudioPreferences.MODE_ERROR_KEY])
        assertFalse(preferences.enabled)
        assertEquals(SpatialAudioMode.FIXED, SpatialAudioMode.preferredFromPreferences(memory.instance))
        preferences.recordShutdownResult(SpatialAudioRootState(false, true))
        assertFalse(memory.values.containsKey(SpatialAudioPreferences.MODE_ERROR_KEY))
    }

    @Test
    fun `late shutdown result cannot overwrite a new selection`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        preferences.setEnabled(false)
        preferences.setEnabled(true)
        preferences.recordShutdownResult(SpatialAudioRootState(false, false, error = "denied"))
        assertTrue(preferences.enabled)
        assertFalse(memory.values.containsKey(SpatialAudioPreferences.MODE_ERROR_KEY))
    }

    @Test
    fun `saved diagnostics round trip and corrupt snapshots fail closed`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        val error = "Root 授权失败：\"权限\"\n详情"
        preferences.saveCapability(SpatialAudioRootState(false, false, error = error))
        assertEquals(error, preferences.capability.error)
        memory.values[SpatialAudioPreferences.CAPABILITY_KEY] = "{}"
        assertFalse(preferences.capability.checked)
    }

    @Test
    fun `mode changes reuse cached helper without another probe`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        preferences.saveCapability(SpatialAudioRootState(true, true))
        val commands = mutableListOf<String>()
        val controller = RootSpatialAudioController("/app.apk", preferences) { command ->
            commands += command
            val headTracked = command.endsWith(" 1 1")
            SpatialRootCommandResult(0, "enabled=true\ndesired=${if (headTracked) 1 else -1}\nactual=-1")
        }

        assertTrue(controller.setMode(SpatialAudioMode.FIXED).supported)
        assertTrue(controller.setMode(SpatialAudioMode.HEAD_TRACKED).supported)
        assertEquals(2, commands.size)
        assertTrue(commands.all { "app_process" in it })
        assertTrue(commands.none { "test -r /dev/uhid" in it })
    }

    @Test
    fun `head tracking is blocked without helper while fixed and off still execute`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        preferences.saveCapability(SpatialAudioRootState(false, true))
        var commands = 0
        val controller = RootSpatialAudioController("/app.apk", preferences) { command ->
            commands++
            SpatialRootCommandResult(0,
                "enabled=${command.endsWith(" 1 -1")}\ndesired=-1\nactual=-1")
        }

        assertFalse(controller.setMode(SpatialAudioMode.HEAD_TRACKED).supported)
        assertEquals(0, commands)
        assertTrue(controller.setMode(SpatialAudioMode.FIXED).supported)
        assertTrue(controller.setMode(SpatialAudioMode.OFF).supported)
        assertEquals(2, commands)
    }

    @Test
    fun `method presence alone does not prove engine support`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        var commands = 0
        val controller = RootSpatialAudioController("/app.apk", preferences) {
            commands++
            SpatialRootCommandResult(0, "level=0\nenabled=false\ndesired=-1\nactual=-1")
        }

        val result = controller.query()
        assertFalse(result.supported)
        assertTrue(result.error!!.contains("空间音频引擎"))
        assertEquals(1, commands)
    }

    @Test
    fun `supported engine without helper keeps fixed audio available`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        var commands = 0
        val controller = RootSpatialAudioController("/app.apk", preferences) { command ->
            commands++
            if ("SpatializerRootCommand" in command) {
                SpatialRootCommandResult(0, "level=1\nenabled=false\ndesired=-1\nactual=-1")
            } else SpatialRootCommandResult(1, "")
        }

        val result = controller.query()
        assertTrue(result.supported)
        assertFalse(result.helperAvailable)
        assertEquals(2, commands)
        assertFalse(preferences.capability.checked) // The settings owner commits the result.
    }

    @Test
    fun `ignored mode writes report failure even when root command exits successfully`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        val controller = RootSpatialAudioController("/app.apk", preferences) {
            SpatialRootCommandResult(0, "enabled=false\ndesired=-1\nactual=-1")
        }

        val result = controller.setMode(SpatialAudioMode.FIXED)
        assertFalse(result.supported)
        assertTrue(result.error!!.contains("系统未应用"))
    }

    @Test
    fun `root rejection and timeout surface distinct reasons`() {
        val memory = MemoryPreferences()
        val preferences = SpatialAudioPreferences(memory.instance, "system-a")
        listOf("Permission denied" to "授权被拒绝", "Root command timed out" to "超时").forEach { (raw, reason) ->
            val controller = RootSpatialAudioController("/app.apk", preferences) {
                SpatialRootCommandResult(1, "", raw)
            }
            val result = controller.query()
            assertFalse(result.supported)
            assertTrue(result.error!!.contains(reason))
        }
    }
}
