package com.flosync.smarthome.ui.localwifi

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

// --- MODIFIED: Changed to AndroidViewModel to safely access the application context ---
class LocalWifiViewModel(application: Application) : AndroidViewModel(application) {

    private val _uiState = MutableStateFlow(LocalWifiUiState())
    val uiState = _uiState.asStateFlow()

    private val deviceIp = "192.168.5.1"
    private val connectivityManager = application.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun onEvent(event: LocalWifiEvent) {
        when (event) {
            LocalWifiEvent.ScanForNetworks -> scanForNetworks()
            is LocalWifiEvent.ConnectToNetwork -> connectToNetwork(event.ssid, event.pass)
            LocalWifiEvent.ClearMessages -> _uiState.update { it.copy(error = null, successMessage = null) }
        }
    }

    private fun scanForNetworks() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null, networks = emptyList()) }
            try {
                val result = makeHttpRequestOverWifi("http://$deviceIp/scannetworks")
                val jsonArray = JSONArray(result)
                val networkList = mutableListOf<String>()
                for (i in 0 until jsonArray.length()) {
                    networkList.add(jsonArray.getString(i))
                }
                _uiState.update { it.copy(isLoading = false, networks = networkList) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = "Failed to scan. Are you connected to the device's Wi-Fi?") }
            }
        }
    }

    private fun connectToNetwork(ssid: String, pass: String) {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, error = null) }
            try {
                val postData = "ssid=${URLEncoder.encode(ssid, "UTF-8")}&password=${URLEncoder.encode(pass, "UTF-8")}"
                val result = makeHttpRequestOverWifi("http://$deviceIp/savewifi", "POST", postData)
                _uiState.update { it.copy(isLoading = false, successMessage = result) }
            } catch (e: Exception) {
                _uiState.update { it.copy(isLoading = false, error = "Failed to save credentials. Please try again.") }
            }
        }
    }

    // --- NEW: This function forces the HTTP request to go over the Wi-Fi network ---
    private suspend fun makeHttpRequestOverWifi(urlString: String, method: String = "GET", postData: String? = null): String {
        return withContext(Dispatchers.IO) {
            val wifiNetwork = findWifiNetwork() ?: throw Exception("Not connected to a Wi-Fi network.")

            // Temporarily bind this process to the Wi-Fi network
            connectivityManager.bindProcessToNetwork(wifiNetwork)

            try {
                val url = URL(urlString)
                // Use the specific network for this connection
                val connection = wifiNetwork.openConnection(url) as HttpURLConnection
                connection.requestMethod = method
                connection.connectTimeout = 5000
                connection.readTimeout = 5000

                if (method == "POST" && postData != null) {
                    connection.doOutput = true
                    val writer = OutputStreamWriter(connection.outputStream)
                    writer.write(postData)
                    writer.flush()
                    writer.close()
                }

                val responseCode = connection.responseCode
                if (responseCode == HttpURLConnection.HTTP_OK) {
                    val reader = BufferedReader(InputStreamReader(connection.inputStream))
                    val response = reader.readText()
                    reader.close()
                    response
                } else {
                    throw Exception("HTTP error code: $responseCode")
                }
            } finally {
                // IMPORTANT: Unbind from the network to restore normal connectivity
                connectivityManager.bindProcessToNetwork(null)
            }
        }
    }

    // --- NEW: Helper function to find the active Wi-Fi network ---
    private fun findWifiNetwork(): Network? {
        return connectivityManager.allNetworks.find { network ->
            connectivityManager.getNetworkCapabilities(network)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        }
    }
}
