package com.iiab.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.NetworkInterface
import java.net.URL
import java.util.Collections

data class ServerSnapshot(
    val url: String,
    val statusJson: String,
    val catalogJson: String?,
    val deviceIp: String,
    val hotspotIp: String,
    val version: String
)

object ServerProbe {
    suspend fun probe(url: String, timeoutMs: Int = 1200): ServerSnapshot? = withContext(Dispatchers.IO) {
        val base = normalizeServerUrl(url, "http://127.0.0.1:8080/")
        val status = httpGet("${base.trimEnd('/')}/status.json", timeoutMs) ?: return@withContext null
        val json = try { JSONObject(status) } catch (_: Exception) { return@withContext null }
        val catalog = httpGet("${base.trimEnd('/')}/catalog.json", timeoutMs)
        ServerSnapshot(
            url = base,
            statusJson = status,
            catalogJson = catalog,
            deviceIp = json.optString("device_ip", ""),
            hotspotIp = json.optJSONObject("hotspot")?.optString("ip", "").orEmpty(),
            version = json.optString("version", "")
        )
    }

    /**
     * Candidate addresses for out-of-the-box setup: loopback first, then the
     * active network's default gateway (usually the IIAB hotspot host), then
     * any private network interface addresses and the saved value last.
     */
    fun autoCandidates(context: Context, configured: String): List<String> {
        val out = LinkedHashSet<String>()
        out.add("http://127.0.0.1:8080/")
        try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (cm != null && android.os.Build.VERSION.SDK_INT >= 23) {
                val lp: LinkProperties? = cm.getLinkProperties(cm.activeNetwork)
                lp?.routes?.forEach { route ->
                    if (route.isDefaultRoute) {
                        val host = route.gateway?.hostAddress
                        if (host != null && !host.contains(":")) out.add("http://$host:8080/")
                    }
                }
            }
        } catch (_: Exception) {
            // Ignore permission or race errors; loopback still works.
        }
        try {
            val ifaces = Collections.list(NetworkInterface.getNetworkInterfaces())
            for (ni in ifaces) {
                if (!ni.isUp || ni.isLoopback) continue
                val addrs = Collections.list(ni.inetAddresses)
                for (addr in addrs) {
                    val host = addr.hostAddress ?: continue
                    if (host.contains(":")) continue
                    if (host.startsWith("192.168.") || host.startsWith("10.") ||
                        host.startsWith("172.16.") || host.startsWith("172.17.") ||
                        host.startsWith("172.18.") || host.startsWith("172.19.") ||
                        host.startsWith("172.2") || host.startsWith("172.3")) {
                        out.add("http://$host:8080/")
                    }
                }
            }
        } catch (_: Exception) {
            // NetworkInterface can throw on restricted devices.
        }
        if (configured.isNotBlank()) out.add(normalizeServerUrl(configured, "http://127.0.0.1:8080/"))
        return out.toList()
    }

    private fun httpGet(url: String, timeoutMs: Int): String? {
        var conn: HttpURLConnection? = null
        return try {
            val c = URL(url).openConnection() as HttpURLConnection
            conn = c
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.instanceFollowRedirects = true
            c.requestMethod = "GET"
            c.useCaches = false
            c.setRequestProperty("Accept", "application/json,text/plain,*/*")
            if (c.responseCode !in 200..299) return null
            c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (_: Exception) {
            null
        } finally {
            try { conn?.disconnect() } catch (_: Exception) {}
        }
    }
}
