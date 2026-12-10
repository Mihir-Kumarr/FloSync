package com.flosync.smarthome.ui.onboarding

import android.net.Uri
import org.json.JSONObject

data class ParsedHubQr(
    val apSsid: String,
    val apPassword: String,
    val prefilledSerial: String? = null
)

object HubQrParser {

    /**
     * Parses FloSync Hub QR codes in any of these formats:
     * 1. Standard Wi-Fi QR (printed by FloSync_Provisioner):
     *    WIFI:T:WPA;S:FloSync-000036;P:AbCd1234EfGh;;
     * 2. JSON payload:
     *    {"ssid":"FloSync-000036","pass":"AbCd1234EfGh","serial":"260918000036"}
     * 3. Deep-link URI:
     *    flosync://setup?ssid=FloSync-000036&pass=AbCd1234EfGh&serial=260918000036
     */
    fun parse(rawValue: String): ParsedHubQr? {
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return null

        if (trimmed.startsWith("WIFI:", ignoreCase = true)) {
            return parseWifiQr(trimmed.substring(5))
        }

        if (trimmed.startsWith("{") && trimmed.endsWith("}")) {
            return parseJsonQr(trimmed)
        }

        if (trimmed.startsWith("flosync://", ignoreCase = true)) {
            return parseUriQr(trimmed)
        }

        return null
    }

    private fun parseWifiQr(body: String): ParsedHubQr? {
        val fields = mutableMapOf<String, String>()
        val current = StringBuilder()
        var escaped = false

        fun flushToken() {
            val token = current.toString()
            current.clear()
            val colonIdx = token.indexOf(':')
            if (colonIdx > 0) {
                val key = token.substring(0, colonIdx).uppercase()
                val value = token.substring(colonIdx + 1)
                fields[key] = value
            }
        }

        for (ch in body) {
            if (escaped) {
                current.append(ch)
                escaped = false
            } else if (ch == '\\') {
                escaped = true
            } else if (ch == ';') {
                flushToken()
            } else {
                current.append(ch)
            }
        }
        if (current.isNotEmpty()) flushToken()

        val ssid = fields["S"]?.trim().orEmpty()
        val password = fields["P"].orEmpty()
        if (ssid.isEmpty()) return null
        return ParsedHubQr(apSsid = ssid, apPassword = password)
    }

    private fun parseJsonQr(raw: String): ParsedHubQr? {
        return try {
            val json = JSONObject(raw)
            val ssid = json.optString("ssid", json.optString("apSsid", "")).trim()
            val pass = json.optString("pass", json.optString("apPassword", json.optString("password", "")))
            val serial = json.optString("serial", json.optString("serialNumber", "")).trim()
                .ifEmpty { null }
            if (ssid.isEmpty()) null else ParsedHubQr(ssid, pass, serial)
        } catch (_: Exception) {
            null
        }
    }

    private fun parseUriQr(raw: String): ParsedHubQr? {
        return try {
            val uri = Uri.parse(raw)
            val ssid = uri.getQueryParameter("ssid").orEmpty().trim()
            val pass = uri.getQueryParameter("pass").orEmpty()
            val serial = uri.getQueryParameter("serial")?.trim()?.ifEmpty { null }
            if (ssid.isEmpty()) null else ParsedHubQr(ssid, pass, serial)
        } catch (_: Exception) {
            null
        }
    }
}
