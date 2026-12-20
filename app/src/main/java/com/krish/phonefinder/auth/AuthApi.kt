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

/** Small REST client. Call from a coroutine; network work runs on IO. */
class AuthApi(
    private val baseUrl: String = BuildConfig.PHONE_FINDER_API_BASE_URL,
    private val client: OkHttpClient = defaultClient()
) {
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    suspend fun requestSignupOtp(email: String) =
        post("api/auth/signup/request-otp", JSONObject().put("email", email))

    suspend fun verifySignupOtp(email: String, name: String, password: String, code: String) =
        post("api/auth/signup/verify-otp", JSONObject().put("email", email).put("name", name).put("password", password).put("code", code))

    suspend fun login(email: String, password: String) =
        post("api/auth/login", JSONObject().put("email", email).put("password", password))

    suspend fun requestPasswordOtp(email: String) =
        post("api/auth/password/request-otp", JSONObject().put("email", email))

    suspend fun resetPassword(email: String, code: String, newPassword: String) =
        post("api/auth/password/reset", JSONObject().put("email", email).put("code", code).put("newPassword", newPassword))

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
        require(normalized.startsWith("https://") ||
            (BuildConfig.DEBUG && normalized.startsWith("http://10.0.2.2:"))) {
            "Configure an HTTPS API URL. HTTP is allowed only for the Android emulator development host."
        }
        return normalized + path.trimStart('/')
    }

    private fun execute(request: Request): JSONObject {
        client.newCall(request).execute().use { result ->
            val body = result.body?.string().orEmpty()
            val json = runCatching { JSONObject(body) }.getOrElse { JSONObject() }
            if (!result.isSuccessful) {
                throw IOException(json.optString("message").ifBlank { "Request failed (${result.code})." })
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
