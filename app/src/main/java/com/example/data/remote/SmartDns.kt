package com.example.data.remote

import android.util.Log
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.IDN
import java.net.InetAddress
import java.net.URLEncoder
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Smart DNS resolver for IPTV portals & streams:
 * 1. Returns IPv4 literals immediately without DNS lookups.
 * 2. Tries Android's normal system DNS first.
 * 3. If system DNS throws UnknownHostException (common on some ISPs, routers, or Android TV boxes),
 *    automatically retries using DNS-over-HTTPS (Cloudflare 1.1.1.1 / 1.0.0.1 & Google 8.8.8.8 / 8.8.4.4)
 *    for both IPv4 (A) and IPv6 (AAAA) records, and reports whether DNS is offline vs NXDOMAIN.
 */
class SmartDns : Dns {

    private data class DohAttemptResult(
        val reachable: Boolean,
        val isNxDomain: Boolean = false,
        val addresses: List<InetAddress> = emptyList(),
        val errorSummary: String? = null,
    )

    private val dohClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(4, TimeUnit.SECONDS)
            .readTimeout(4, TimeUnit.SECONDS)
            .retryOnConnectionFailure(false)
            .build()
    }

    override fun lookup(hostname: String): List<InetAddress> {
        val raw = hostname.trim().trimEnd('.')
        if (raw.isEmpty()) throw UnknownHostException("Empty hostname")

        val cleanHost = runCatching { IDN.toASCII(raw) }.getOrDefault(raw)

        // 1. Fast path for IPv4 literal
        parseIpv4Literal(cleanHost)?.let { bytes ->
            return listOf(InetAddress.getByAddress(cleanHost, bytes))
        }

        // 2. Standard system DNS (always tried first)
        try {
            val sys = Dns.SYSTEM.lookup(cleanHost)
            if (sys.isNotEmpty()) return sys
        } catch (e: UnknownHostException) {
            Log.w("SmartDns", "System DNS failed for '$cleanHost', trying DoH fallback: ${e.message}")
        }

        // 3. Fallback DoH endpoints by literal IP so they never trigger recursive DNS lookup
        val encoded = runCatching { URLEncoder.encode(cleanHost, "UTF-8") }.getOrDefault(cleanHost)
        val dohUrls = listOf(
            "https://1.1.1.1/dns-query?name=$encoded&type=A",
            "https://8.8.8.8/resolve?name=$encoded&type=A",
            "https://1.0.0.1/dns-query?name=$encoded&type=A",
            "https://8.8.4.4/resolve?name=$encoded&type=A",
        )
        var anyDohReachable = false
        var nxDomainDetected = false
        var lastDohErr: String? = null

        for (url in dohUrls) {
            val result = resolveViaDoH(url = url, hostname = cleanHost, recordType = 1)
            if (result.reachable) anyDohReachable = true
            if (result.isNxDomain) nxDomainDetected = true
            if (result.errorSummary != null) lastDohErr = result.errorSummary
            if (result.addresses.isNotEmpty()) return result.addresses
            if (result.isNxDomain) break
        }

        // 4. Last-resort IPv6 (AAAA) lookup only if domain exists and DoH is reachable
        if (anyDohReachable && !nxDomainDetected) {
            val ipv6Urls = listOf(
                "https://1.1.1.1/dns-query?name=$encoded&type=AAAA",
                "https://8.8.8.8/resolve?name=$encoded&type=AAAA",
            )
            for (url in ipv6Urls) {
                val result = resolveViaDoH(url = url, hostname = cleanHost, recordType = 28)
                if (result.addresses.isNotEmpty()) return result.addresses
            }
        }

        val detail = when {
            nxDomainDetected -> "Domain \"$cleanHost\" does not exist (NXDOMAIN). The provider URL may be expired, changed, or misspelled."
            !anyDohReachable -> "Unable to reach DNS for \"$cleanHost\" (no internet or restricted network${lastDohErr?.let { ": $it" }.orEmpty()})."
            else -> "Unable to resolve host \"$cleanHost\": No A/AAAA IP address returned."
        }
        throw UnknownHostException(detail)
    }

    private fun parseIpv4Literal(host: String): ByteArray? {
        val parts = host.split('.')
        if (parts.size != 4) return null
        val bytes = ByteArray(4)
        for (i in 0 until 4) {
            val value = parts[i].toIntOrNull() ?: return null
            if (value !in 0..255) return null
            bytes[i] = value.toByte()
        }
        return bytes
    }

    private fun resolveViaDoH(
        url: String,
        hostname: String,
        recordType: Int,
    ): DohAttemptResult {
        return runCatching {
            val req = Request.Builder()
                .url(url.toHttpUrl())
                .header("Accept", "application/dns-json")
                .build()
            dohClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@use DohAttemptResult(
                        reachable = true,
                        errorSummary = "DoH HTTP ${resp.code}",
                    )
                }
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val status = json.optInt("Status", 0)
                if (status == 3) {
                    Log.w("SmartDns", "DoH NXDOMAIN for '$hostname' via $url")
                    return@use DohAttemptResult(reachable = true, isNxDomain = true)
                }
                val answers = json.optJSONArray("Answer")
                    ?: return@use DohAttemptResult(reachable = true)
                val addresses = mutableListOf<InetAddress>()
                for (i in 0 until answers.length()) {
                    val ans = answers.optJSONObject(i) ?: continue
                    if (ans.optInt("type", 0) == recordType) {
                        val ip = ans.optString("data").trim()
                        if (ip.isEmpty()) continue
                        val addr = if (recordType == 1) {
                            parseIpv4Literal(ip)?.let { InetAddress.getByAddress(hostname, it) }
                        } else {
                            runCatching {
                                val rawBytes = InetAddress.getByName(ip).address
                                InetAddress.getByAddress(hostname, rawBytes)
                            }.getOrNull()
                        }
                        if (addr != null) addresses += addr
                    }
                }
                DohAttemptResult(reachable = true, addresses = addresses)
            }
        }.onFailure { err ->
            Log.w("SmartDns", "DoH lookup failed ($url): ${err.message}")
        }.getOrElse { err ->
            DohAttemptResult(
                reachable = false,
                errorSummary = err.message ?: err::class.java.simpleName,
            )
        }
    }
}
