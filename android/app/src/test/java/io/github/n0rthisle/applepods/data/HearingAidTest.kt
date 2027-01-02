package io.github.n0rthisle.applepods.data

import androidx.compose.runtime.mutableStateOf
import io.github.n0rthisle.applepods.bluetooth.ATTHandles
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Test

class HearingAidTest {
    @Test
    fun writesTheProfileMarkerRequiredByAirPodsPro3() = runBlocking {
        val current = ByteArray(104)
        current[0] = 0x02
        current[1] = 0x00
        current[2] = 0x60
        current[103] = 0x3f
        val sent = AtomicReference<ByteArray?>()
        val job = mutableStateOf<Job?>(null)

        sendHearingAidSettings(
            currentData = current,
            hearingAidSettings = HearingAidSettings(
                leftEQ = FloatArray(8),
                rightEQ = FloatArray(8),
                leftAmplification = 0f,
                rightAmplification = 0f,
                leftTone = 0f,
                rightTone = 0f,
                leftConversationBoost = false,
                rightConversationBoost = false,
                leftAmbientNoiseReduction = 0f,
                rightAmbientNoiseReduction = 0f,
                netAmplification = 0f,
                balance = 0f,
                ownVoiceAmplification = 0f,
            ),
            debounceJob = job,
            sender = { handle, value ->
                check(handle == ATTHandles.HEARING_AID)
                sent.set(value.copyOf())
            },
            scope = this,
        )
        delay(150)

        assertArrayEquals(byteArrayOf(0x02, 0x02, 0x64, 0x00), sent.get()!!.copyOfRange(0, 4))
    }
}
