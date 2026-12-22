package com.krish.phonefinder.auth

import com.krish.phonefinder.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** HTTP failure with a status code retained for session handling. */
class ApiException(val statusCode: Int, message: String) : IOException(message)

/** Small REST client. Call from a coroutine; network work runs on IO. */
class AuthApi(
    private val baseUrl: String = BuildConfig.PHONE_FINDER_API_BASE_URL,
    private val client: OkHttpClient = defaultClient()
) {
    /** Called when any authenticated endpoint reports an expired/invalid session. */
    var onUnauthorized: (() -> Unit)? = null
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun signup(name: String, email: String, password: String) =
        post("api/auth/signup", JSONObject().put("name", name).put("email", email).put("password", password))

    suspend fun login(email: String, password: String) =
        post("api/auth/login", JSONObject().put("email", email).put("password", password))


    suspend fun getDevices(token: String): JSONObject = authorized("api/devices", token, "GET")

    suspend fun getDeviceRecovery(token: String, deviceId: String): JSONObject =
        authorized("api/devices/$deviceId/recovery", token, "GET")

    suspend fun deleteDevice(token: String, deviceId: String): JSONObject =
        authorized("api/devices/$deviceId", token, "DELETE", JSONObject())

    suspend fun registerDevice(token: String, deviceKey: String, deviceName: String, manufacturer: String, model: String): JSONObject =
        authorized("api/devices/register", token, "POST", JSONObject()
            .put("deviceKey", deviceKey).put("deviceName", deviceName)
            .put("manufacturer", manufacturer).put("model", model))

    suspend fun uploadLocation(
        token: String,
        deviceId: String,
        latitude: Double,
        longitude: Double,
        source: String,
        recordedAt: Long = System.currentTimeMillis()
    ): JSONObject = authorized("api/locations", token, "POST", JSONObject()
        .put("deviceId", deviceId)
        .put("latitude", latitude)
        .put("longitude", longitude)
        .put("source", source)
        .put("recordedAt", java.time.Instant.ofEpochMilli(recordedAt).toString()))

    suspend fun clearLocations(token: String): JSONObject = authorized("api/locations", token, "DELETE", JSONObject())

    suspend fun getLocations(token: String, deviceId: String? = null): JSONObject {
        val query = deviceId?.takeIf { it.isNotBlank() }?.let { "&deviceId=$it" }.orEmpty()
        return authorized("api/locations?limit=500$query", token, "GET")
    }

    suspend fun reportDeviceStatus(
        token: String, deviceId: String, bluetoothEnabled: Boolean?,
        locationEnabled: Boolean?, internetConnected: Boolean?, batteryLevel: Int?,
        recoveryReady: Boolean, lostModeActive: Boolean
    ): JSONObject {
        val payload = JSONObject()
        bluetoothEnabled?.let { payload.put("bluetoothEnabled", it) }
        locationEnabled?.let { payload.put("locationEnabled", it) }
        internetConnected?.let { payload.put("internetConnected", it) }
        batteryLevel?.let { payload.put("batteryLevel", it) }
        payload.put("recoveryReady", recoveryReady)
        payload.put("lostModeActive", lostModeActive)
        return authorized("api/devices/$deviceId/status", token, "PATCH", payload)
    }

    suspend fun setRelayOptIn(token: String, enabled: Boolean): JSONObject =
        authorized("api/relay/opt-in", token, "PUT", JSONObject().put("enabled", enabled))

    suspend fun getRelayOptIn(token: String): JSONObject =
        authorized("api/relay/opt-in", token, "GET")

    suspend fun getRelayBeacons(token: String): JSONObject =
        authorized("api/relay/beacons", token, "GET")

    suspend fun provisionRelayBeacon(token: String, deviceId: String): JSONObject =
        authorized("api/relay/beacons/$deviceId", token, "POST", JSONObject())

    suspend fun uploadRelaySighting(
        token: String,
        beaconToken: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        rssi: Int,
        seenAt: Long = System.currentTimeMillis()
    ): JSONObject = authorized("api/relay/sightings", token, "POST", JSONObject()
        .put("beaconToken", beaconToken)
        .put("latitude", latitude)
        .put("longitude", longitude)
        .put("accuracyMeters", accuracyMeters?.toDouble() ?: JSONObject.NULL)
        .put("rssi", rssi)
        .put("seenAt", java.time.Instant.ofEpochMilli(seenAt).toString()))

    suspend fun getRelaySightings(token: String, deviceId: String): JSONObject =
        authorized("api/relay/sightings/$deviceId", token, "GET")

    suspend fun queueRemoteAlarm(token: String, deviceId: String): JSONObject =
        authorized("api/relay/alarm/$deviceId", token, "POST", JSONObject())

    suspend fun pollRemoteAlarm(token: String, deviceId: String): JSONObject =
        authorized("api/relay/alarm/$deviceId/pending", token, "GET")

    suspend fun setLostMode(token: String, deviceId: String, active: Boolean): JSONObject =
        authorized("api/lost-mode/$deviceId", token, "PUT", JSONObject().put("isActive", active))

    suspend fun getLostMode(token: String, deviceId: String): JSONObject =
        authorized("api/lost-mode/$deviceId", token, "GET")

    suspend fun changePassword(token: String, currentPassword: String, newPassword: String): JSONObject =
        authorized("api/auth/password", token, "PUT", JSONObject()
            .put("currentPassword", currentPassword).put("newPassword", newPassword))

    suspend fun deleteAccount(token: String, password: String): JSONObject =
        authorized("api/auth/account", token, "DELETE", JSONObject().put("password", password))

    private suspend fun authorized(path: String, token: String, method: String, payload: JSONObject? = null): JSONObject =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(endpoint(path)).header("Authorization", "Bearer $token")
            when (method) {
                "POST" -> builder.post(payload!!.toString().toRequestBody(jsonType))
                "PUT" -> builder.put(payload!!.toString().toRequestBody(jsonType))
                "PATCH" -> builder.patch(payload!!.toString().toRequestBody(jsonType))
                "DELETE" -> builder.delete(payload!!.toString().toRequestBody(jsonType))
                else -> builder.get()
            }
            execute(builder.build())
        }

    suspend fun currentUser(token: String): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(endpoint("api/auth/me"))
            .header("Authorization", "Bearer $token").get().build()
        execute(request)
    }

    private suspend fun post(path: String, payload: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(endpoint(path))
            .post(payload.toString().toRequestBody(jsonType)).build()
        execute(request)
    }

    private fun endpoint(path: String): String {
        val normalized = baseUrl.trim().trimEnd('/') + "/"
        require(normalized.startsWith("https://")) {
            "Configure an HTTPS API URL before using cloud authentication."
        }
        return normalized + path.trimStart('/')
    }

    private fun execute(request: Request): JSONObject {
        client.newCall(request).execute().use { result ->
            val body = result.body?.string().orEmpty()
            val json = runCatching { JSONObject(body) }.getOrElse { JSONObject() }
            if (!result.isSuccessful) {
                if (result.code == 401) runCatching { onUnauthorized?.invoke() }
                throw ApiException(result.code, json.optString("message").ifBlank { "Request failed (${result.code})." })
            }
            return json
        }
    }

    companion object {
        private fun defaultClient() = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(20, TimeUnit.SECONDS)
            .build()
    }
}
