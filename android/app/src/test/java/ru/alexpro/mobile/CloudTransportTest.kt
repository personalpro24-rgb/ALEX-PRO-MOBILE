package ru.alexpro.mobile

import okhttp3.*
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class CloudTransportTest {
    @Test fun compatiblePreservesAllAddressesAndPrefersIpv4() {
        val v6 = InetAddress.getByName("2001:db8::1")
        val v4 = InetAddress.getByName("192.0.2.1")
        val v4b = InetAddress.getByName("192.0.2.2")
        assertEquals(listOf(v4,v4b,v6),CloudTransport.ipv4First(listOf(v6,v4,v4b)))
        assertEquals(listOf(v6),CloudTransport.ipv4First(listOf(v6)))
    }

    @Test fun routesHaveIndependentPoolsAndDoNotRelaxTls() {
        val t = CloudTransport()
        val normal = t.client(CloudRoute.NORMAL,false)
        val compatible = t.client(CloudRoute.COMPATIBLE,false)
        assertTrue(normal.protocols.contains(Protocol.HTTP_2))
        assertEquals(listOf(Protocol.HTTP_1_1),compatible.protocols)
        assertNotSame(normal.connectionPool,compatible.connectionPool)
        assertSame(normal.hostnameVerifier,compatible.hostnameVerifier)
        assertEquals(normal.certificatePinner,compatible.certificatePinner)
        assertFalse(compatible.followRedirects)
        assertFalse(compatible.retryOnConnectionFailure)
        val gateway = t.client(CloudRoute.GATEWAY,false)
        assertNotSame(normal.connectionPool,gateway.connectionPool)
        assertNotSame(compatible.connectionPool,gateway.connectionPool)
        assertSame(normal.hostnameVerifier,gateway.hostnameVerifier)
        assertEquals(normal.certificatePinner,gateway.certificatePinner)
        assertFalse(gateway.followRedirects)
        assertFalse(gateway.followSslRedirects)
        assertFalse(gateway.retryOnConnectionFailure)
        assertEquals(CloudRoute.GATEWAY,CloudRoute.NORMAL.alternate())
        assertEquals(CloudRoute.GATEWAY,CloudRoute.COMPATIBLE.alternate())
        assertEquals(CloudRoute.COMPATIBLE,CloudRoute.GATEWAY.alternate())
        assertEquals(CloudRoute.GATEWAY,CloudRoute.initial(true))
        assertEquals(CloudRoute.NORMAL,CloudRoute.initial(false))
    }

    @Test fun fixedOriginsAndAllowedPaths() {
        val chat = "/functions/v1/alex-chat"
        assertEquals("https://alex-pro-gateway.personalpro24.workers.dev"+chat,CloudRoute.GATEWAY.url(chat))
        assertEquals(BuildConfig.SUPABASE_URL+chat,CloudRoute.NORMAL.url(chat))
        assertEquals(BuildConfig.SUPABASE_URL+chat,CloudRoute.COMPATIBLE.url(chat))
        for (route in CloudRoute.entries) {
            assertTrue(route.url("/auth/v1/token?grant_type=refresh_token").startsWith("https://"))
            assertTrue(route.url("/rest/v1/rpc/alex_chat_recover").startsWith("https://"))
            assertThrows(IllegalArgumentException::class.java) { route.url("https://other.invalid") }
            assertThrows(IllegalArgumentException::class.java) { route.url("/rest/v1/alex_chat_turns") }
        }
    }

    @Test fun traceSeparatesPreSendFromAmbiguousFailureAndTls() {
        val call = OkHttpClient().newCall(Request.Builder().url("https://example.com").build())
        val trace = CloudTrace()
        trace.dnsStart(call,"example.com")
        val failure = CloudNetworkFailure(SocketTimeoutException(),trace,CloudRoute.COMPATIBLE)
        assertTrue(failure.safeBeforeSend)
        assertTrue(GroqEngine.describe(failure).contains("DNS"))
        trace.requestHeadersStart(call)
        trace.responseHeadersStart(call)
        assertFalse(failure.safeBeforeSend)
        assertTrue(GroqEngine.describe(failure).contains("ожидание HTTP"))
        val tls = CloudNetworkFailure(SSLHandshakeException("test"),CloudTrace(),CloudRoute.NORMAL)
        assertTrue(tls.isTlsFailure)
    }
}

