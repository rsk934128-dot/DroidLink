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

    private val bootstrapClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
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
            val dohAddrs = resolveViaDoh(cleanHost)

            // Prefer alternate DoH-resolved IPs first if system DNS returned a throttled edge IP,
            // then keep system addresses as backup without duplicates.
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

        private fun resolveViaDoh(hostname: String): List<InetAddress> {
            val endpoints = listOf(
                "https://1.1.1.1/dns-query?name=$hostname&type=A",
                "https://8.8.8.8/resolve?name=$hostname&type=A"
            )
            val resolved = mutableListOf<InetAddress>()
            for (url in endpoints) {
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
                                if (ans.optInt("type", -1) != 1) continue
                                val ip = ans.optString("data", "").trim()
                                if (ipv4Regex.matches(ip)) {
                                    runCatching { InetAddress.getByName(ip) }.getOrNull()?.let { add(it) }
                                }
                            }
                        }
                    }
                }.getOrDefault(emptyList())
                if (batch.isNotEmpty()) {
                    resolved.addAll(batch)
                    break
                }
            }
            return resolved
        }
    }
}
