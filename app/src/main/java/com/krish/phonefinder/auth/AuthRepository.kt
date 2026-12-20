package com.krish.phonefinder.auth

import android.content.Context
import org.json.JSONObject

/** Coordinates API calls and secure persistence of the login session. */
class AuthRepository(context: Context, private val api: AuthApi = AuthApi()) {
    private val tokenStore = SecureTokenStore(context)

    suspend fun signup(name: String, email: String, password: String): JSONObject =
        api.signup(name, email, password).also(::persistSession)

    suspend fun login(email: String, password: String): JSONObject =
        api.login(email, password).also(::persistSession)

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
