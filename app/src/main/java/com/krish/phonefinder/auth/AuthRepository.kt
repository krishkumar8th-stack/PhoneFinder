package com.krish.phonefinder.auth

import android.content.Context
import org.json.JSONObject

/** Coordinates API calls and secure persistence of the login session. */
class AuthRepository(context: Context, private val api: AuthApi = AuthApi()) {
    private val tokenStore = SecureTokenStore(context)

    init {
        api.onUnauthorized = tokenStore::clear
    }

    suspend fun signup(name: String, email: String, password: String): JSONObject =
        api.signup(name, email, password).also(::persistSession)

    suspend fun login(email: String, password: String): JSONObject =
        api.login(email, password).also(::persistSession)


    suspend fun getDevices(): JSONObject = api.getDevices(requireToken())

    suspend fun getDeviceRecovery(deviceId: String): JSONObject = api.getDeviceRecovery(requireToken(), deviceId)

    suspend fun deleteDevice(deviceId: String): JSONObject = api.deleteDevice(requireToken(), deviceId)

    suspend fun registerDevice(deviceKey: String, deviceName: String, manufacturer: String, model: String): JSONObject =
        api.registerDevice(requireToken(), deviceKey, deviceName, manufacturer, model)

    suspend fun uploadLocation(
        deviceId: String,
        latitude: Double,
        longitude: Double,
        source: String,
        recordedAt: Long = System.currentTimeMillis()
    ): JSONObject = api.uploadLocation(
        requireToken(), deviceId, latitude, longitude, source, recordedAt
    )

    suspend fun getLocations(deviceId: String? = null): JSONObject = api.getLocations(requireToken(), deviceId)

    suspend fun reportDeviceStatus(deviceId: String, bluetoothEnabled: Boolean?, locationEnabled: Boolean?, internetConnected: Boolean?, batteryLevel: Int?, recoveryReady: Boolean, lostModeActive: Boolean): JSONObject =
        api.reportDeviceStatus(requireToken(), deviceId, bluetoothEnabled, locationEnabled, internetConnected, batteryLevel, recoveryReady, lostModeActive)

    suspend fun clearLocations(): JSONObject = api.clearLocations(requireToken())

    suspend fun setRelayOptIn(enabled: Boolean): JSONObject = api.setRelayOptIn(requireToken(), enabled)

    suspend fun getRelayOptIn(): JSONObject = api.getRelayOptIn(requireToken())

    suspend fun getRelayBeacons(): JSONObject = api.getRelayBeacons(requireToken())

    suspend fun provisionRelayBeacon(deviceId: String): JSONObject = api.provisionRelayBeacon(requireToken(), deviceId)

    suspend fun uploadRelaySighting(
        beaconToken: String,
        latitude: Double,
        longitude: Double,
        accuracyMeters: Float?,
        rssi: Int,
        seenAt: Long = System.currentTimeMillis()
    ): JSONObject = api.uploadRelaySighting(
        requireToken(), beaconToken, latitude, longitude, accuracyMeters, rssi, seenAt
    )

    suspend fun getRelaySightings(deviceId: String): JSONObject = api.getRelaySightings(requireToken(), deviceId)

    suspend fun queueRemoteAlarm(deviceId: String): JSONObject = api.queueRemoteAlarm(requireToken(), deviceId)

    suspend fun pollRemoteAlarm(deviceId: String): JSONObject = api.pollRemoteAlarm(requireToken(), deviceId)

    suspend fun setLostMode(deviceId: String, active: Boolean): JSONObject =
        api.setLostMode(requireToken(), deviceId, active)

    suspend fun getLostMode(deviceId: String): JSONObject = api.getLostMode(requireToken(), deviceId)

    suspend fun changePassword(currentPassword: String, newPassword: String): JSONObject =
        api.changePassword(requireToken(), currentPassword, newPassword).also(::persistSession)

    suspend fun deleteAccount(password: String): JSONObject =
        api.deleteAccount(requireToken(), password)

    private fun requireToken(): String = tokenStore.read()
        ?: throw java.io.IOException("Please sign in again.")

    suspend fun currentUser(): JSONObject? {
        val token = tokenStore.read() ?: return null
        return try {
            api.currentUser(token)
        } catch (error: ApiException) {
            if (error.statusCode == 401) tokenStore.clear()
            throw error
        }
    }

    fun logout() = tokenStore.clear()

    fun hasSession(): Boolean = tokenStore.read() != null

    private fun persistSession(response: JSONObject) {
        val token = response.optString("token")
        check(token.isNotBlank()) { "The server did not return a session token." }
        tokenStore.save(token)
    }
}
