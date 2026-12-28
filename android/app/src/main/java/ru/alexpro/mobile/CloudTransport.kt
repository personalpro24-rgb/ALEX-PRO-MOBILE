package ru.alexpro.mobile

import okhttp3.*
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/** Same trusted HTTPS origin and Android proxy/VPN on both routes. */
internal enum class CloudRoute { NORMAL, COMPATIBLE;
    fun alternate() = if (this == NORMAL) COMPATIBLE else NORMAL
}

internal class CloudTrace : EventListener() {
    @Volatile var stage = "подключение"; private set
    @Volatile var sent = false; private set
    override fun dnsStart(call: Call, domainName: String) { stage = "DNS" }
    override fun connectStart(call: Call, inetSocketAddress: InetSocketAddress, proxy: Proxy) { stage = "TCP" }
    override fun secureConnectStart(call: Call) { stage = "TLS" }
    override fun requestHeadersStart(call: Call) { sent = true; stage = "отправка HTTP" }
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

internal class CloudTransport {
    private fun build(route: CloudRoute): OkHttpClient {
        val b = OkHttpClient.Builder()
            .connectTimeout(7, TimeUnit.SECONDS).readTimeout(80, TimeUnit.SECONDS)
            .writeTimeout(10, TimeUnit.SECONDS).callTimeout(88, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(3, 45, TimeUnit.SECONDS))
            .eventListenerFactory { call -> call.request().tag(CloudTrace::class.java) ?: EventListener.NONE }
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
    private fun base(route: CloudRoute) = if (route == CloudRoute.NORMAL) normal else compatible
    private val normalShort = short(normal)
    private val compatibleShort = short(compatible)
    private fun short(client: OkHttpClient) = client.newBuilder()
        .readTimeout(12,TimeUnit.SECONDS).callTimeout(18,TimeUnit.SECONDS).build()
    fun client(route: CloudRoute, short: Boolean): OkHttpClient =
        if (!short) base(route) else if (route == CloudRoute.NORMAL) normalShort else compatibleShort
    fun evict(route: CloudRoute) { base(route).connectionPool.evictAll() }
    fun reset() { normal.connectionPool.evictAll(); compatible.connectionPool.evictAll() }
    companion object {
        internal fun ipv4First(addresses: List<InetAddress>): List<InetAddress> =
            addresses.sortedBy { if (it is Inet4Address) 0 else 1 }
    }
}
