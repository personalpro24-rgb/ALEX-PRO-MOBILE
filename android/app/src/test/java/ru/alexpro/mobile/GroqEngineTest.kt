package ru.alexpro.mobile
import org.junit.Assert.*
import org.junit.Test
class GroqEngineTest {
    @Test fun mapsModesWithoutModelIds() {
        assertEquals("auto",GroqEngine.requestMode("Авто"))
        assertEquals("fast",GroqEngine.requestMode("Быстро"))
        assertEquals("smart",GroqEngine.requestMode("Умно"))
        assertEquals("auto",GroqEngine.requestMode("obsolete"))
    }
}
