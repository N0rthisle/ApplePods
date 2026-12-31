package io.github.n0rthisle.applepods.presentation.navigation

import io.github.n0rthisle.applepods.data.Capability
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VendorAttNavigationTest {
    @Test
    fun routineListeningPagesDoNotRequestAtt() {
        assertNull(Screen.AirPodsSettings.vendorAttCapability)
        assertNull(Screen.AppSettings.vendorAttCapability)
        assertNull(Screen.Equalizer.vendorAttCapability)
    }

    @Test
    fun hearingAndAccessibilityPagesRequestAttForSupportedHeadphones() {
        assertEquals(Capability.LOUD_SOUND_REDUCTION, Screen.Accessibility.vendorAttCapability)
        assertEquals(Capability.LOUD_SOUND_REDUCTION, Screen.HearingProtection.vendorAttCapability)
        assertEquals(Capability.HEARING_AID, Screen.HearingAid.vendorAttCapability)
        assertEquals(Capability.HEARING_AID, Screen.HearingAidAdjustments.vendorAttCapability)
        assertEquals(Capability.HEARING_AID, Screen.UpdateHearingTest.vendorAttCapability)
    }
}
