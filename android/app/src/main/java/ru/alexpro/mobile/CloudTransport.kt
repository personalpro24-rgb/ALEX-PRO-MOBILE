package ru.alexpro.mobile

import okhttp3.*
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** Fixed HTTPS origins; never follow redirects or accept a runtime proxy URL. */
internal enum class CloudRoute { NORMAL, COMPATIBLE, GATEWAY;
    val origin: String get() = if (this == GATEWAY) BuildConfig.SUPABASE_GATEWAY_URL else BuildConfig.SUPABASE_URL
    fun alternate() = if (this == GATEWAY) COMPATIBLE else GATEWAY
    fun url(path: String): String {
        require(path in setOf("/auth/v1/signup", "/auth/v1/token?grant_type=refresh_token",
            "/functions/v1/alex-chat", "/rest/v1/rpc/alex_chat_recover"))
        return origin + path
    }
    companion object {
        fun initial(wifiOrVpn: Boolean) = if (wifiOrVpn) COMPATIBLE else NORMAL
    }
}

internal class CloudTrace : EventListener() {
    @Volatile var stage = "подключение"; private set
    @Volatile var sent = false; private set
    override fun dnsStart(call: Call, domainName: String) { stage = "DNS" }
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) { stage = "TCP" }
    override fun secureConnectStart(call: Call) { stage = "TLS" }
    override fun requestHeadersStart(call: Call) { sent = true; stage = "отправка HTTP" }
    override fun requestHeadersEnd(call: Call, request: Request) { stage = "заголовки HTTP отправлены" }
    override fun requestBodyStart(call: Call) { stage = "отправка тела HTTP" }
    override fun requestBodyEnd(call: Call, byteCount: Long) { stage = "тело HTTP отправлено, ожидание ответа" }
    override fun responseHeadersStart(call: Call) { stage = "ожидание HTTP" }
    override fun responseHeadersEnd(call: Call, response: Response) { stage = "ответ HTTP" }
    override fun responseBodyStart(call: Call) { stage = "чтение ответа" }
}

internal class CloudNetworkFailure(
    cause: IOException, val trace: CloudTrace, val route: CloudRoute, val auth: Boolean = false
) : IOException(cause.message, cause) {
    val safeBeforeSend get() = !trace.sent
    val isTlsFailure get() = generateSequence<Throwable>(cause) { it.cause }.any { it is SSLException || it is java.security.cert.CertificateException }
}

internal object CloudAuthPolicy {
    val first = CloudRoute.COMPATIBLE
    val fallback = CloudRoute.GATEWAY
    fun canFallback(failure: CloudNetworkFailure, stopped: Boolean) =
        !stopped && failure.route == first && failure.safeBeforeSend && !failure.isTlsFailure
}
internal class CloudTransport {
    private fun build(route: CloudRoute): OkHttpClient {
        val b = OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS).readTimeout(if (route == CloudRoute.GATEWAY) 68 else 32, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS).callTimeout(if (route == CloudRoute.GATEWAY) 75 else 40, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(3, 45, TimeUnit.SECONDS))
            .eventListenerFactory { call -> call.request().tag(CloudTrace::class.java) ?: EventListener.NONE }
        // Some networks silently drop idle connections. Keep NORMAL mobile HTTP/2
        // unchanged; compatible and backup requests must not reuse idle sockets.
        if (route == CloudRoute.COMPATIBLE) {
            b.connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
            b.addInterceptor { chain ->
                chain.proceed(chain.request().newBuilder().header("Connection", "close").build())
            }
        } else if (route == CloudRoute.GATEWAY) {
            // Preserve a healthy HTTP/2 session; do not keep an HTTP/1.x path idle.
            b.addNetworkInterceptor { chain ->
                val request = chain.request()
                val protocol = chain.connection()?.protocol()
                chain.proceed(if (protocol == Protocol.HTTP_1_1 || protocol == Protocol.HTTP_1_0)
                    request.newBuilder().header("Connection", "close").build() else request)
            }
        }
        if (route == CloudRoute.COMPATIBLE) {
            b.protocols(listOf(Protocol.HTTP_1_1))
            b.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> = ipv4First(Dns.SYSTEM.lookup(hostname))
            })
        }
        return b.build()
    }
    private val normal = build(CloudRoute.NORMAL)
    private val compatible = build(CloudRoute.COMPATIBLE)
    private val gateway = build(CloudRoute.GATEWAY)
    private fun base(route: CloudRoute) = when (route) { CloudRoute.NORMAL -> normal; CloudRoute.COMPATIBLE -> compatible; CloudRoute.GATEWAY -> gateway }
    // Auth is intentionally separate from chat routing: limited latency, IPv4-first
    // and HTTP/1.1 on both fixed origins, no transparent POST retries.
    private fun authClient(route: CloudRoute) = base(route).newBuilder()
        .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
        .protocols(listOf(Protocol.HTTP_1_1))
        .dns(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = ipv4First(Dns.SYSTEM.lookup(hostname))
        })
        .readTimeout(25, TimeUnit.SECONDS).callTimeout(32, TimeUnit.SECONDS).build()
    private val directAuth = authClient(CloudRoute.COMPATIBLE)
    private val gatewayAuth = authClient(CloudRoute.GATEWAY)
    fun auth(route: CloudRoute): OkHttpClient = if (route == CloudRoute.GATEWAY) gatewayAuth else directAuth
    private val normalShort = short(normal)
    private val compatibleShort = short(compatible)
    private val gatewayShort = short(gateway)
    private fun short(client: OkHttpClient) = client.newBuilder()
        .readTimeout(12,TimeUnit.SECONDS).callTimeout(18,TimeUnit.SECONDS).build()
    fun client(route: CloudRoute, short: Boolean): OkHttpClient =
        if (!short) base(route) else when (route) { CloudRoute.NORMAL -> normalShort; CloudRoute.COMPATIBLE -> compatibleShort; CloudRoute.GATEWAY -> gatewayShort }
    fun evict(route: CloudRoute) { base(route).connectionPool.evictAll() }
    fun reset() { normal.connectionPool.evictAll(); compatible.connectionPool.evictAll(); gateway.connectionPool.evictAll() }
    companion object {
        internal fun ipv4First(addresses: List<InetAddress>): List<InetAddress> =
            addresses.sortedBy { if (it is Inet4Address) 0 else 1 }
    }
}

