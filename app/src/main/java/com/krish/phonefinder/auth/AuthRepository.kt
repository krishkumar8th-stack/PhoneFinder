package com.krish.phonefinder.auth

import android.content.Context
import org.json.JSONObject

/** Coordinates API calls and secure persistence of the login session. */
class AuthRepository(context: Context, private val api: AuthApi = AuthApi()) {
    private val tokenStore = SecureTokenStore(context)

    suspend fun login(email: String, password: String): JSONObject =
        api.login(email, password).also(::persistSession)

    suspend fun requestSignupOtp(email: String) = api.requestSignupOtp(email)

    suspend fun verifySignupOtp(email: String, name: String, password: String, code: String): JSONObject =
        api.verifySignupOtp(email, name, password, code).also(::persistSession)

    suspend fun requestPasswordOtp(email: String) = api.requestPasswordOtp(email)

    suspend fun resetPassword(email: String, code: String, newPassword: String) =
        api.resetPassword(email, code, newPassword)

    suspend fun currentUser(): JSONObject? {
        val token = tokenStore.read() ?: return null
        return try {
            api.currentUser(token)
        } catch (error: java.io.IOException) {
            if (error.message?.contains("401") == true) tokenStore.clear()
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
