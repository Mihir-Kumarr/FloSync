package com.flosync.smarthome.ui.onboarding

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.EOFException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.SocketException
import java.net.URL
import java.net.URLEncoder
import kotlin.coroutines.resume

data class HubApStatus(
    val serialNumber: String,
    val deviceId: String,
    val firmwareVersion: String,
    val hardwareRevision: String,
    val isClaimed: Boolean
)

class HubApProvisioningClient(context: Context) {

    companion object {
        private const val HUB_AP_BASE_URL = "http://192.168.4.1"
        private const val CONNECT_TIMEOUT_MS = 35_000L
        private const val HTTP_TIMEOUT_MS = 10_000
        private const val SCAN_TIMEOUT_MS = 16_000
    }

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    @Volatile
    private var activeCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var boundNetwork: Network? = null

    fun supportsAutomaticApConnection(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    /**
     * Prompts the Android system Wi-Fi Bootstrap sheet to connect directly to the Hub's AP
     * (no Location permission required on Android 10+) and binds this process to the AP network.
     */
    suspend fun connectToHubAp(apSsid: String, apPassword: String): Result<Unit> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(
                IllegalStateException("Automatic AP switching requires Android 10+. Connect to \"$apSsid\" in Wi-Fi Settings and tap Continue.")
            )
        }

        disconnectFromHubAp()

        val result = withTimeoutOrNull(CONNECT_TIMEOUT_MS) {
            suspendCancellableCoroutine<Result<Unit>> { cont ->
                val specifierBuilder = WifiNetworkSpecifier.Builder().setSsid(apSsid)
                if (apPassword.isNotEmpty()) {
                    specifierBuilder.setWpa2Passphrase(apPassword)
                }

                val request = NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(specifierBuilder.build())
                    .build()

                val callback = object : ConnectivityManager.NetworkCallback() {
                    override fun onAvailable(network: Network) {
                        boundNetwork = network
                        connectivityManager.bindProcessToNetwork(network)
                        if (cont.isActive) {
                            cont.resume(Result.success(Unit))
                        }
                    }

                    override fun onUnavailable() {
                        disconnectFromHubAp()
                        if (cont.isActive) {
                            cont.resume(
                                Result.failure(
                                    Exception("Could not connect to Hub Wi-Fi \"$apSsid\". Make sure the Hub is powered on and in AP mode (blue blip LED).")
                                )
                            )
                        }
                    }

                    override fun onLost(network: Network) {
                        if (boundNetwork == network) {
                            boundNetwork = null
                            connectivityManager.bindProcessToNetwork(null)
                        }
                    }
                }

                activeCallback = callback
                cont.invokeOnCancellation {
                    disconnectFromHubAp()
                }

                try {
                    connectivityManager.requestNetwork(request, callback)
                } catch (e: Exception) {
                    disconnectFromHubAp()
                    if (cont.isActive) {
                        cont.resume(Result.failure(e))
                    }
                }
            }
        }

        return result ?: run {
            disconnectFromHubAp()
            Result.failure(
                Exception("Timed out connecting to \"$apSsid\". Confirm the Hub is powered on and nearby, then try again.")
            )
        }
    }

    /**
     * Releases the temporary Hub AP network so the phone immediately returns to normal internet.
     */
    fun disconnectFromHubAp() {
        val cb = activeCallback
        activeCallback = null
        boundNetwork = null
        try {
            connectivityManager.bindProcessToNetwork(null)
        } catch (_: Exception) {
        }
        if (cb != null) {
            try {
                connectivityManager.unregisterNetworkCallback(cb)
            } catch (_: Exception) {
            }
        }
    }

    suspend fun fetchHubStatus(): Result<HubApStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val body = executeHttpRequest("$HUB_AP_BASE_URL/api/status", "GET", HTTP_TIMEOUT_MS)
            val json = JSONObject(body)
            val serial = json.optString("serial", "").trim()
            if (serial.isEmpty()) {
                throw IllegalStateException("Hub responded without a valid serial number.")
            }
            HubApStatus(
                serialNumber = serial,
                deviceId = json.optString("deviceId", "FloSync Hub"),
                firmwareVersion = json.optString("fw", ""),
                hardwareRevision = json.optString("hw", "REV-B"),
                isClaimed = json.optBoolean("claimed", false)
            )
        }
    }

    suspend fun scanAvailableNetworks(): Result<List<String>> = withContext(Dispatchers.IO) {
        runCatching {
            val body = executeHttpRequest("$HUB_AP_BASE_URL/api/scan", "GET", SCAN_TIMEOUT_MS)
            val array = JSONArray(body)
            val networks = LinkedHashSet<String>()
            for (i in 0 until array.length()) {
                val ssid = array.optString(i, "").trim()
                if (ssid.isNotEmpty()) {
                    networks.add(ssid)
                }
            }
            networks.toList()
        }
    }

    suspend fun saveHomeWifi(ssid: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val encodedSsid = URLEncoder.encode(ssid, "UTF-8")
            val encodedPass = URLEncoder.encode(password, "UTF-8")
            val url = "$HUB_AP_BASE_URL/api/wifi?ssid=$encodedSsid&pass=$encodedPass"
            try {
                executeHttpRequest(url, "POST", HTTP_TIMEOUT_MS)
            } catch (e: Exception) {
                // ESP8266 immediately begins switching its radio to STA right after writing
                // the HTTP 200 response; treat a clean socket drop after POST as accepted.
                if (e is EOFException || e is SocketException) {
                    "Wi-Fi saved! Hub is connecting..."
                } else {
                    throw e
                }
            }
        }
    }

    private fun executeHttpRequest(urlString: String, method: String, timeoutMs: Int): String {
        val url = URL(urlString)
        val network = boundNetwork
        val connection = (if (network != null) {
            network.openConnection(url)
        } else {
            url.openConnection()
        }) as HttpURLConnection

        try {
            connection.requestMethod = method
            connection.connectTimeout = timeoutMs
            connection.readTimeout = timeoutMs
            connection.useCaches = false
            connection.setRequestProperty("Connection", "close")
            if (method == "POST") {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(0)
            }

            val statusCode = connection.responseCode
            val stream = if (statusCode in 200..299) connection.inputStream else connection.errorStream
            val body = stream?.use { input ->
                BufferedReader(InputStreamReader(input)).readText()
            }.orEmpty()

            if (statusCode !in 200..299) {
                throw IllegalStateException("Hub returned HTTP $statusCode: ${body.ifBlank { "Request failed" }}")
            }
            return body
        } finally {
            connection.disconnect()
        }
    }
}
