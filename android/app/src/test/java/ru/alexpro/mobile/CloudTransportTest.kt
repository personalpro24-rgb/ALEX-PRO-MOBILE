package ru.alexpro.mobile

import okhttp3.*
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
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
        assertEquals(CloudRoute.COMPATIBLE,CloudRoute.initial(true))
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
    @Test fun compatibleAndGatewayHttp1ConsecutivePostsUseSeparateConnections() {
        for (route in listOf(CloudRoute.COMPATIBLE, CloudRoute.GATEWAY)) {
        val server = java.net.ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 4000
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        val accepted = java.util.concurrent.atomic.AtomicInteger()
        val result = executor.submit<Boolean> {
            val sockets = mutableListOf<java.net.Socket>()
            try {
                repeat(2) {
                    val socket = server.accept().also { sockets.add(it); accepted.incrementAndGet() }
                    socket.soTimeout = 3000
                    val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                    val request = input.readLine()
                    assertTrue(request.startsWith("POST "))
                    var line = input.readLine()
                    var length = 0
                    var close = false
                    while (!line.isNullOrEmpty()) {
                        if (line.startsWith("Content-Length:", true)) length = line.substringAfter(":").trim().toInt()
                        if (line.equals("Connection: close", true)) close = true
                        line = input.readLine()
                    }
                    assertTrue(close)
                    repeat(length) { assertTrue(input.read() >= 0) }
                    // Deliberately keep both server sockets open, like a stale idle path.
                    socket.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 2\r\nContent-Type: text/plain\r\n\r\nOK".toByteArray())
                    socket.getOutputStream().flush()
                }
                true
            } finally { sockets.forEach { runCatching { it.close() } } }
        }
        try {
            val client = CloudTransport().client(route,false)
            val url = "http://127.0.0.1:"+server.localPort+"/test"
            repeat(2) {
                val req = Request.Builder().url(url).post("x".toRequestBody("text/plain".toMediaType())).build()
                client.newCall(req).execute().use { assertEquals("OK",it.body!!.string()) }
            }
            assertTrue(result.get(5, java.util.concurrent.TimeUnit.SECONDS))
            assertEquals(2, accepted.get())
        } finally { server.close(); executor.shutdownNow() }
        }
    }

    @Test fun partialPostIsNeverAutomaticallyReplayed() {
        val server = java.net.ServerSocket(0, 10, java.net.InetAddress.getByName("127.0.0.1"))
        server.soTimeout = 2000
        val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
        val accepted = java.util.concurrent.atomic.AtomicInteger()
        val task = executor.submit<Int> {
            server.accept().use { socket ->
                accepted.incrementAndGet()
                socket.soTimeout = 2000
                val input = socket.getInputStream().bufferedReader(Charsets.US_ASCII)
                var line = input.readLine()
                while (!line.isNullOrEmpty()) line = input.readLine()
                input.read()
                // Simulate a connection reset after the body began, not a clean failure before send.
                socket.setSoLinger(true, 0)
            }
            server.soTimeout = 600
            try { server.accept().use { accepted.incrementAndGet() } } catch (_: java.net.SocketTimeoutException) { }
            accepted.get()
        }
        try {
            val trace = CloudTrace()
            val client = CloudTransport().auth(CloudRoute.COMPATIBLE)
            val req = Request.Builder().url("http://127.0.0.1:"+server.localPort+"/auth")
                .tag(CloudTrace::class.java,trace)
                .post("x".repeat(1024).toRequestBody("application/json".toMediaType())).build()
            val e = assertThrows(java.io.IOException::class.java) { client.newCall(req).execute().close() }
            val failure = CloudNetworkFailure(e,trace,CloudRoute.COMPATIBLE,auth=true)
            assertFalse(failure.safeBeforeSend)
            assertFalse(CloudAuthPolicy.canFallback(failure,false))
            assertEquals(1,task.get(5,java.util.concurrent.TimeUnit.SECONDS))
            assertFalse(client.retryOnConnectionFailure)
        } finally { server.close(); executor.shutdownNow() }
    }
    @Test fun authUsesIndependentDirectFirstAndBoundedClients() {
        val t = CloudTransport()
        assertEquals(CloudRoute.COMPATIBLE, CloudAuthPolicy.first)
        assertEquals(CloudRoute.GATEWAY, CloudAuthPolicy.fallback)
        for (r in listOf(CloudAuthPolicy.first, CloudAuthPolicy.fallback)) {
            val c = t.auth(r)
            assertEquals(listOf(Protocol.HTTP_1_1), c.protocols)
            assertEquals(25000,c.readTimeoutMillis)
            assertEquals(32000,c.callTimeoutMillis)
            assertFalse(c.followRedirects)
            assertFalse(c.retryOnConnectionFailure)
            assertSame(t.client(r,false).hostnameVerifier,c.hostnameVerifier)
        }
    }

    @Test fun authFallbackOnlyBeforeSendAndNeverAfterHeadersOrBody() {
        val call = OkHttpClient().newCall(Request.Builder().url("https://example.com").build())
        val trace = CloudTrace()
        val failure = CloudNetworkFailure(SocketTimeoutException(),trace,CloudRoute.COMPATIBLE,auth=true)
        assertTrue(CloudAuthPolicy.canFallback(failure,false))
        assertFalse(CloudAuthPolicy.canFallback(failure,true))
        val tls = CloudNetworkFailure(SSLHandshakeException("test"),trace,CloudRoute.COMPATIBLE,auth=true)
        assertFalse(CloudAuthPolicy.canFallback(tls,false))
        trace.requestHeadersStart(call)
        assertFalse(CloudAuthPolicy.canFallback(failure,false))
        trace.responseHeadersStart(call)
        trace.responseBodyStart(call)
        assertFalse(CloudAuthPolicy.canFallback(failure,false))
        assertFalse(CloudAuthPolicy.canFallback(CloudNetworkFailure(SocketTimeoutException(),CloudTrace(),CloudRoute.GATEWAY,auth=true),false))
    }

}

