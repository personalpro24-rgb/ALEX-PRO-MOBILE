package ru.alexpro.mobile

import org.junit.Assert.*
import org.junit.Test

class GroqEngineTest {
    @Test fun prefersQualityAndSpeed() {
        val models=listOf("llama-3.1-8b-instant","llama-3.3-70b-versatile","openai/gpt-oss-20b")
        assertEquals("llama-3.3-70b-versatile",GroqEngine.choose(models,"",false))
        assertEquals("llama-3.1-8b-instant",GroqEngine.choose(models,"",true))
        assertEquals("openai/gpt-oss-20b",GroqEngine.choose(models,"openai/gpt-oss-20b",true))
    }
    @Test fun handlesDeprecatedSelection() {
        assertEquals("new-model",GroqEngine.choose(listOf("new-model"),"removed-model",false))
    }
    @Test fun excludesNonChatModels() {
        assertFalse(GroqEngine.isChatModel("whisper-large-v3"))
        assertFalse(GroqEngine.isChatModel("meta-llama/llama-guard-4"))
        assertFalse(GroqEngine.isChatModel("canopylabs/orpheus-v1-english"))
        assertTrue(GroqEngine.isChatModel("openai/gpt-oss-120b"))
    }
}
