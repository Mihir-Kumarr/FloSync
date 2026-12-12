package com.flosync.smarthome.ui.onboarding

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.net.wifi.WifiNetworkSpecifier
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

class WifiDisabledException(
    message: String = "Phone Wi-Fi is turned off. Turn on Wi-Fi to connect to your FloSync Hub."
) : IllegalStateException(message)

data class HubApStatus(
    val serialNumber: String,
    val deviceId: String,
    val firmwareVersion: String,
    val hardwareRevision: String,
    val isClaimed: Boolean,
    val savedWifiSsid: String = "",
    val savedWifiPassword: String = ""
)

data class ScannedWifiNetwork(
    val ssid: String,
    val isOpen: Boolean = false,
    val rssi: Int = -65
)

data class HubApFullStatus(
    val serialNumber: String = "",
    val deviceId: String = "",
    val hardwareRevision: String = "",
    val firmwareVersion: String = "",
    val wifiSsid: String = "",
    val savedWifiSsid: String = "",
    val savedWifiPassword: String = "",
    val ipAddress: String = "",
    val waterLevel: Int = 0,
    val distanceCm: Int = -1,
    val tankCapacity: Int = 1000,
    val isAutoMode: Boolean = true,
    val isMotorOn: Boolean = false,
    val sensorStatus: String = "Offline",
    val isFault: Boolean = false,
    val faultReason: String = "NONE",
    val dryRunState: String = "IDLE",
    val dryRunCooldownSec: Int = 0,
    val isClaimed: Boolean = false,
    val runSeconds: Long = 0L
)

class HubApProvisioningClient(context: Context) {

    companion object {
        private const val HUB_AP_BASE_URL = "http://192.168.4.1"
        private const val CONNECT_TIMEOUT_MS = 35_000L
        private const val HTTP_TIMEOUT_MS = 10_000
        private const val SCAN_TIMEOUT_MS = 16_000
        private const val WIFI_CACHE_PREFS = "flosync_home_wifi_cache"
        private const val KEY_PASS_PREFIX = "pass_"
        private const val KEY_LAST_SSID = "last_home_ssid"
    }

    private val appContext = context.applicationContext
    private val connectivityManager =
        appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private val wifiManager =
        appContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    private val wifiCachePrefs =
        appContext.getSharedPreferences(WIFI_CACHE_PREFS, Context.MODE_PRIVATE)

    @Volatile
    private var activeCallback: ConnectivityManager.NetworkCallback? = null

    @Volatile
    private var boundNetwork: Network? = null

    fun supportsAutomaticApConnection(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q

    fun isWifiEnabled(): Boolean {
        return try {
            wifiManager.isWifiEnabled
        } catch (_: Exception) {
            true
        }
    }

    fun hasInternetConnection(): Boolean {
        return try {
            val activeNet = connectivityManager.activeNetwork ?: return false
            val caps = connectivityManager.getNetworkCapabilities(activeNet) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Enables Wi-Fi directly on Android 9 and below.
     * On Android 10+ (API 29+), Android requires showing the native Settings Panel (`createEnableWifiIntent()`).
     */
    fun tryEnableWifiDirectly(): Boolean {
        if (isWifiEnabled()) return true
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return try {
                @Suppress("DEPRECATION")
                wifiManager.setWifiEnabled(true)
            } catch (_: Exception) {
                false
            }
        }
        return false
    }

    fun createEnableWifiIntent(): Intent {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }
    }

    suspend fun waitForWifiEnabled(timeoutMs: Long = 6_000L): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            if (isWifiEnabled()) return true
            delay(250L)
        }
        return isWifiEnabled()
    }

    fun rememberHomeWifiCredentials(ssid: String, password: String) {
        val trimmed = ssid.trim()
        if (trimmed.isEmpty()) return
        wifiCachePrefs.edit()
            .putString(KEY_LAST_SSID, trimmed)
            .putString(KEY_PASS_PREFIX + trimmed, password)
            .apply()
    }

    fun getRememberedHomeWifiPassword(ssid: String): String? {
        val trimmed = ssid.trim()
        if (trimmed.isEmpty()) return null
        return if (wifiCachePrefs.contains(KEY_PASS_PREFIX + trimmed)) {
            wifiCachePrefs.getString(KEY_PASS_PREFIX + trimmed, null)
        } else {
            null
        }
    }

    fun getLastRememberedHomeSsid(): String {
        return wifiCachePrefs.getString(KEY_LAST_SSID, "").orEmpty()
    }

    /**
     * Prompts the Android system Wi-Fi Bootstrap sheet to connect directly to the Hub's AP
     * (no Location permission required on Android 10+) and binds this process to the AP network.
     */
    suspend fun connectToHubAp(apSsid: String, apPassword: String): Result<Unit> {
        if (!isWifiEnabled()) {
            if (tryEnableWifiDirectly()) {
                waitForWifiEnabled(5_000L)
            }
            if (!isWifiEnabled()) {
                return Result.failure(WifiDisabledException())
            }
        }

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
                                    Exception("Could not connect to Hub Wi-Fi \"$apSsid\". Make sure the Hub is powered on and in AP mode (magenta blip LED).")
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
            val savedSsid = json.optString("savedSsid", "").trim()
            val savedPass = json.optString("savedPass", "")
            if (savedSsid.isNotEmpty() && savedPass.isNotEmpty()) {
                rememberHomeWifiCredentials(savedSsid, savedPass)
            }
            HubApStatus(
                serialNumber = serial,
                deviceId = json.optString("deviceId", "FloSync Hub"),
                firmwareVersion = json.optString("fw", ""),
                hardwareRevision = json.optString("hw", "REV-B"),
                isClaimed = json.optBoolean("claimed", false),
                savedWifiSsid = savedSsid,
                savedWifiPassword = savedPass
            )
        }
    }

    suspend fun scanDetailedNetworks(): Result<List<ScannedWifiNetwork>> = withContext(Dispatchers.IO) {
        runCatching {
            val body = executeHttpRequest("$HUB_AP_BASE_URL/api/scan?details=1", "GET", SCAN_TIMEOUT_MS)
            val array = JSONArray(body)
            val bestBySsid = LinkedHashMap<String, ScannedWifiNetwork>()
            for (i in 0 until array.length()) {
                val obj = array.optJSONObject(i)
                val entry = if (obj != null) {
                    val ssid = obj.optString("ssid", "").trim()
                    if (ssid.isEmpty()) continue
                    ScannedWifiNetwork(
                        ssid = ssid,
                        isOpen = obj.optBoolean("open", false),
                        rssi = obj.optInt("rssi", -65)
                    )
                } else {
                    val ssid = array.optString(i, "").trim()
                    if (ssid.isEmpty()) continue
                    // Older firmware fallback: security unknown, default to secured=false/open=false
                    ScannedWifiNetwork(ssid = ssid, isOpen = false, rssi = -65)
                }
                val existing = bestBySsid[entry.ssid]
                if (existing == null || entry.rssi > existing.rssi) {
                    bestBySsid[entry.ssid] = entry
                }
            }
            bestBySsid.values.sortedByDescending { it.rssi }
        }
    }

    suspend fun scanAvailableNetworks(): Result<List<String>> {
        return scanDetailedNetworks().map { list -> list.map { it.ssid } }
    }

    suspend fun saveHomeWifi(ssid: String, password: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val encodedSsid = URLEncoder.encode(ssid, "UTF-8")
            val encodedPass = URLEncoder.encode(password, "UTF-8")
            val url = "$HUB_AP_BASE_URL/api/wifi?ssid=$encodedSsid&pass=$encodedPass"
            val response = try {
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
            rememberHomeWifiCredentials(ssid, password)
            response
        }
    }

    suspend fun fetchFullHubStatus(): Result<HubApFullStatus> = withContext(Dispatchers.IO) {
        runCatching {
            val body = executeHttpRequest("$HUB_AP_BASE_URL/api/status", "GET", 6_000)
            val json = JSONObject(body)
            val modeText = json.optString("mode", "AUTO")
            val savedSsid = json.optString("savedSsid", "").trim()
            val savedPass = json.optString("savedPass", "")
            if (savedSsid.isNotEmpty() && savedPass.isNotEmpty()) {
                rememberHomeWifiCredentials(savedSsid, savedPass)
            }
            HubApFullStatus(
                serialNumber = json.optString("serial", "").trim(),
                deviceId = json.optString("deviceId", "FloSync Hub"),
                hardwareRevision = json.optString("hw", "REV-B"),
                firmwareVersion = json.optString("fw", ""),
                wifiSsid = json.optString("wifi", ""),
                savedWifiSsid = savedSsid,
                savedWifiPassword = savedPass,
                ipAddress = json.optString("ip", ""),
                waterLevel = json.optInt("level", 0).coerceIn(0, 100),
                distanceCm = json.optInt("dist", -1),
                tankCapacity = json.optInt("cap", 1000).coerceAtLeast(100),
                isAutoMode = modeText.equals("AUTO", ignoreCase = true),
                isMotorOn = json.optBoolean("pump", false),
                sensorStatus = json.optString("sensor", "Offline"),
                isFault = json.optBoolean("fault", false),
                faultReason = json.optString("faultReason", "NONE"),
                dryRunState = json.optString("dryRunState", "IDLE"),
                dryRunCooldownSec = json.optInt("cooldown", 0),
                isClaimed = json.optBoolean("claimed", false),
                runSeconds = json.optLong("runSec", 0L)
            )
        }
    }

    suspend fun sendPumpStart(): Result<String> = withContext(Dispatchers.IO) {
        runCatching { executeHttpRequest("$HUB_AP_BASE_URL/api/start", "POST", 6_000) }
    }

    suspend fun sendPumpStop(): Result<String> = withContext(Dispatchers.IO) {
        runCatching { executeHttpRequest("$HUB_AP_BASE_URL/api/stop", "POST", 6_000) }
    }

    suspend fun sendSetMode(isAuto: Boolean): Result<String> = withContext(Dispatchers.IO) {
        val mode = if (isAuto) "auto" else "manual"
        runCatching { executeHttpRequest("$HUB_AP_BASE_URL/api/mode?set=$mode", "POST", 6_000) }
    }

    suspend fun sendClearFault(): Result<String> = withContext(Dispatchers.IO) {
        runCatching { executeHttpRequest("$HUB_AP_BASE_URL/api/clearfault", "POST", 6_000) }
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
