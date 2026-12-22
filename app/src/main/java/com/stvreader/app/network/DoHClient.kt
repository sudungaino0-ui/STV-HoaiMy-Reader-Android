package com.stvreader.app.network

import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import okhttp3.CacheControl
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.dnsoverhttps.DnsOverHttps
import java.net.InetAddress
import java.util.concurrent.TimeUnit

enum class DohProvider(val label: String, val endpoint: String) {
    GOOGLE("Google DoH 8.8.8.8", "https://dns.google/dns-query"),
    CLOUDFLARE("Cloudflare DoH 1.1.1.1", "https://1.1.1.1/dns-query")
}

class DoHClient(
    initialProvider: DohProvider = DohProvider.GOOGLE
) {
    @Volatile
    var activeProvider: DohProvider = initialProvider
        private set

    private val bootstrapClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    private val googleDoh: Dns = DnsOverHttps.Builder()
        .client(bootstrapClient)
        .url("https://dns.google/dns-query".toHttpUrl())
        .bootstrapDnsHosts(
            InetAddress.getByName("8.8.8.8"),
            InetAddress.getByName("8.8.4.4")
        )
        .build()

    private val cloudflareDoh: Dns = DnsOverHttps.Builder()
        .client(bootstrapClient)
        .url("https://1.1.1.1/dns-query".toHttpUrl())
        .bootstrapDnsHosts(
            InetAddress.getByName("1.1.1.1"),
            InetAddress.getByName("1.0.0.1")
        )
        .build()

    private val failoverDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val primary = if (activeProvider == DohProvider.GOOGLE) googleDoh else cloudflareDoh
            val secondary = if (activeProvider == DohProvider.GOOGLE) cloudflareDoh else googleDoh
            return try {
                primary.lookup(hostname)
            } catch (_: Exception) {
                secondary.lookup(hostname)
            }
        }
    }

    val httpClient: OkHttpClient = bootstrapClient.newBuilder()
        .dns(failoverDns)
        .followRedirects(true)
        .build()

    fun switchProvider(provider: DohProvider) {
        activeProvider = provider
    }

    /**
     * Chặn và định tuyến mọi request của WebView tới sangtacviet.com qua DoHClient.
     * Hỗ trợ cờ forceNoCache = true sau khi ứng dụng mở lại từ trạng thái vuốt tắt.
     */
    fun interceptWebViewRequest(
        request: WebResourceRequest,
        forceNoCache: Boolean
    ): WebResourceResponse? {
        val url = request.url.toString()
        if (!url.startsWith("https://") && !url.startsWith("http://")) return null

        val host = request.url.host?.lowercase() ?: return null
        val isSangTacViet = host == "sangtacviet.com" || host.endsWith(".sangtacviet.com") ||
            host.contains("sangtacviet.")
        if (!isSangTacViet) return null

        return try {
            val reqBuilder = Request.Builder()
                .url(url)
                .method(request.method, null)

            request.requestHeaders.forEach { (key, value) ->
                if (!key.equals("Accept-Encoding", ignoreCase = true)) {
                    reqBuilder.header(key, value)
                }
            }

            if (forceNoCache) {
                reqBuilder.cacheControl(CacheControl.FORCE_NETWORK)
                reqBuilder.header("Cache-Control", "no-cache, no-store, must-revalidate")
                reqBuilder.header("Pragma", "no-cache")
            }

            val response = httpClient.newCall(reqBuilder.build()).execute()
            val body = response.body ?: return null
            val contentType = response.header("Content-Type", "text/html; charset=utf-8") ?: "text/html"
            val mimeType = contentType.substringBefore(";").trim()
            val charset = contentType.substringAfter("charset=", "UTF-8").substringBefore(";").trim()

            WebResourceResponse(
                mimeType,
                charset,
                response.code,
                response.message.ifBlank { "OK" },
                response.headers.toMultimap().mapValues { it.value.joinToString(", ") },
                body.byteStream()
            )
        } catch (_: Exception) {
            null
        }
    }
}
