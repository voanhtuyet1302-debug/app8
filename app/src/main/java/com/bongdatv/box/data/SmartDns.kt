package com.bongdatv.box.data

import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Tu dong vuot chan DNS nha mang tren Android TV Box bang Cloudflare 1.1.1.1 (DNS-over-HTTPS)
 * neu DNS mac dinh cua nha mang chan ten mien xoilacz.ca.
 */
class SmartDns : Dns {

    private val dohClient = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .build()

    override fun lookup(hostname: String): List<InetAddress> {
        try {
            val sysResult = Dns.SYSTEM.lookup(hostname)
            val valid = sysResult.filterNot { addr ->
                val ip = addr.hostAddress ?: ""
                ip == "127.0.0.1" || ip == "0.0.0.0" || ip == "::1"
            }
            if (valid.isNotEmpty()) {
                return valid
            }
        } catch (_: Exception) {
            // Chuyen sang Cloudflare DoH ben duoi
        }

        val dohAddresses = resolveViaCloudflareDoh(hostname)
        if (dohAddresses.isNotEmpty()) {
            return dohAddresses
        }
        throw UnknownHostException("Unable to resolve host: $hostname")
    }

    private fun resolveViaCloudflareDoh(hostname: String): List<InetAddress> {
        return try {
            val url = "https://1.1.1.1/dns-query?name=$hostname&type=A"
            val req = Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .build()
            dohClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return emptyList()
                val body = resp.body?.string() ?: return emptyList()
                val json = JSONObject(body)
                val answers = json.optJSONArray("Answer") ?: return emptyList()
                val result = mutableListOf<InetAddress>()
                for (i in 0 until answers.length()) {
                    val item = answers.getJSONObject(i)
                    if (item.optInt("type") == 1) {
                        val ip = item.optString("data").trim()
                        if (ip.isNotEmpty()) {
                            result.add(InetAddress.getByName(ip))
                        }
                    }
                }
                result
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
