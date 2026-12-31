package io.github.n0rthisle.applepods.notifications

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ConnectionIslandTest {
    @Test fun previouslyDisabledStaysOff() {
        assertFalse(ConnectionIsland.fromLegacy("OFF"))
    }

    @Test fun bothEnabledChoicesUseTheSystemWindow() {
        assertTrue(ConnectionIsland.fromLegacy("OFFICIAL"))
        assertTrue(ConnectionIsland.fromLegacy("APPLEPODS"))
    }

    @Test fun noPriorChoiceKeepsTheSystemDefault() {
        assertTrue(ConnectionIsland.fromLegacy(null))
    }
}
