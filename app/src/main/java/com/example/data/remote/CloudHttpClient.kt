package com.example.data.remote

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.ConnectException
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException

/**
 * Shared OkHttp configuration with DNS-over-HTTPS (Cloudflare / Google) fallback
 * to work around carrier DNS throttling or flaky single-edge routing on mobile networks.
 */
object CloudHttpClient {

    private data class CachedDnsEntry(
        val addresses: List<InetAddress>,
        val expiresAtMs: Long
    )

    private val dohCache = ConcurrentHashMap<String, CachedDnsEntry>()
    private val ipv4Regex = Regex("^\\d{1,3}(\\.\\d{1,3}){3}$")

    private val ipv6Regex = Regex("^[0-9a-fA-F:]+$")

    private val bootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(3, TimeUnit.SECONDS)
            .readTimeout(3, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    val primaryClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(14, TimeUnit.SECONDS)
            .writeTimeout(16, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    val fallbackDohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(ResilientFallbackDns)
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(16, TimeUnit.SECONDS)
            .writeTimeout(18, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }

    fun onNetworkChanged() {
        dohCache.clear()
        runCatching { bootstrapClient.dispatcher.cancelAll() }
        runCatching { primaryClient.dispatcher.cancelAll() }
        runCatching { fallbackDohClient.dispatcher.cancelAll() }
        runCatching { bootstrapClient.connectionPool.evictAll() }
        runCatching { primaryClient.connectionPool.evictAll() }
        runCatching { fallbackDohClient.connectionPool.evictAll() }
    }

    fun isRetryableNetworkFailure(error: Throwable): Boolean {
        return error is SocketTimeoutException ||
            error is ConnectException ||
            error is UnknownHostException ||
            error is SSLException ||
            error is IOException
    }

    /**
     * Executes [block] on [primaryClient], and if a transport/DNS/TLS timeout occurs,
     * transparently retries once with [fallbackDohClient] which resolves alternate anycast IPs via DoH.
     */
    inline fun <T> executeWithFallback(block: (OkHttpClient) -> T): T {
        return try {
            block(primaryClient)
        } catch (firstErr: Throwable) {
            if (!isRetryableNetworkFailure(firstErr)) throw firstErr
            block(fallbackDohClient)
        }
    }

    private object ResilientFallbackDns : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val cleanHost = hostname.trim().lowercase()
            val now = System.currentTimeMillis()
            val cached = dohCache[cleanHost]
            if (cached != null && cached.expiresAtMs > now && cached.addresses.isNotEmpty()) {
                return cached.addresses
            }

            val systemAddrs = runCatching { Dns.SYSTEM.lookup(cleanHost) }.getOrDefault(emptyList())
            val systemHasIpv4 = systemAddrs.any { it is java.net.Inet4Address }
            val systemHasIpv6 = systemAddrs.any { it is java.net.Inet6Address }
            val dohAddrs = resolveViaDoh(cleanHost, preferIpv6First = systemHasIpv6 && !systemHasIpv4)

            val merged = LinkedHashMap<String, InetAddress>()
            for (addr in dohAddrs) {
                addr.hostAddress?.let { merged.putIfAbsent(it, addr) }
            }
            for (addr in systemAddrs) {
                addr.hostAddress?.let { merged.putIfAbsent(it, addr) }
            }

            val result = merged.values.toList()
            if (result.isEmpty()) {
                throw UnknownHostException("Unable to resolve host: $cleanHost")
            }
            dohCache[cleanHost] = CachedDnsEntry(result, now + 60_000L)
            return result
        }

        private fun resolveViaDoh(hostname: String, preferIpv6First: Boolean): List<InetAddress> {
            val v6Endpoints = listOf(
                "https://dns.google/resolve?name=$hostname&type=AAAA",
                "https://cloudflare-dns.com/dns-query?name=$hostname&type=AAAA"
            )
            val v4Endpoints = listOf(
                "https://1.1.1.1/dns-query?name=$hostname&type=A",
                "https://8.8.8.8/resolve?name=$hostname&type=A"
            )
            val endpoints = if (preferIpv6First) {
                v6Endpoints + v4Endpoints
            } else {
                v4Endpoints + v6Endpoints
            }
            val resolved = mutableListOf<InetAddress>()
            for (url in endpoints) {
                val expectedType = if (url.endsWith("AAAA")) 28 else 1
                val batch = runCatching {
                    val req = Request.Builder()
                        .url(url)
                        .header("Accept", "application/dns-json")
                        .get()
                        .build()
                    bootstrapClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use emptyList<InetAddress>()
                        val raw = resp.body?.string().orEmpty()
                        val json = JSONObject(raw)
                        val answers = json.optJSONArray("Answer") ?: return@use emptyList<InetAddress>()
                        buildList {
                            for (i in 0 until answers.length()) {
                                val ans = answers.optJSONObject(i) ?: continue
                                if (ans.optInt("type", -1) != expectedType) continue
                                val ip = ans.optString("data", "").trim()
                                val valid = if (expectedType == 1) ipv4Regex.matches(ip) else (ip.contains(":") && ipv6Regex.matches(ip))
                                if (valid) {
                                    runCatching { InetAddress.getByName(ip) }.getOrNull()?.let { add(it) }
                                }
                            }
                        }
                    }
                }.getOrDefault(emptyList())
                if (batch.isNotEmpty()) {
                    resolved.addAll(batch)
                    if (expectedType == 1 || preferIpv6First) break
                }
            }
            return resolved
        }
    }
}
