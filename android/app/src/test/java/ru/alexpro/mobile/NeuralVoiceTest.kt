package ru.alexpro.mobile

import org.junit.Assert.*
import org.junit.Test

class NeuralVoiceTest {
    @Test fun selectedVoiceRoundTripsWithoutChangingSpeaker() {
        assertEquals(10, NeuralVoice.entries.size)
        assertEquals((0..9).toSet(), NeuralVoice.entries.map { it.sid }.toSet())
        for (voice in NeuralVoice.entries) {
            assertEquals(voice, NeuralVoice.fromId(voice.id))
            assertEquals(voice.id.startsWith("f"), voice.sid in 0..4)
        }
        assertEquals(NeuralVoice.M1, NeuralVoice.fromId(null))
    }
}
