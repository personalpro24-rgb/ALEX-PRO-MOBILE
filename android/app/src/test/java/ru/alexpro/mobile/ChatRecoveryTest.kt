package ru.alexpro.mobile
import org.junit.Test
import org.junit.Assert.*
class ChatRecoveryTest {
    @Test fun modeMapping() {
        assertEquals("auto",GroqEngine.requestMode("Авто"))
        assertEquals("fast",GroqEngine.requestMode("Быстро"))
        assertEquals("smart",GroqEngine.requestMode("Умно"))
    }
    @Test fun networkFailuresAreActionable(){
        assertTrue(GroqEngine.describe(java.net.UnknownHostException()).contains("VPN"))
        assertTrue(GroqEngine.describe(java.net.SocketTimeoutException()).contains("вовремя"))
        assertTrue(GroqEngine.describe(javax.net.ssl.SSLException("test")).contains("защищённого"))
        assertTrue(GroqEngine.describe(java.net.ConnectException()).contains("подключиться"))
    }
}
