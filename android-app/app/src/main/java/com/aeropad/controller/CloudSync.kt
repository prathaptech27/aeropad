package com.aeropad.controller

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object CloudSync {
    // Replace with your Supabase Project URL and anon key
    private const val SUPABASE_URL = "https://your-real-project-id.supabase.co"
    private const val SUPABASE_ANON_KEY = "your-real-anon-key"

    data class AuthResult(val ok: Boolean, val userId: String = "", val token: String = "", val error: String = "")
    data class BackupData(val profilesJson: String, val settingsJson: String)

    fun signUp(email: String, password: String): AuthResult =
        authRequest("/auth/v1/signup", email, password)

    fun signIn(email: String, password: String): AuthResult =
        authRequest("/auth/v1/token?grant_type=password", email, password)

    private fun authRequest(endpoint: String, email: String, password: String): AuthResult {
        return try {
            val conn = (URL("$SUPABASE_URL$endpoint").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("apikey", SUPABASE_ANON_KEY)
                setRequestProperty("Content-Type", "application/json")
                doOutput = true
                connectTimeout = 8000
                readTimeout = 8000
            }
            val body = JSONObject().put("email", email.trim()).put("password", password).toString()
            conn.outputStream.use { it.write(body.toByteArray()) }

            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val resp = stream?.bufferedReader()?.readText() ?: "{}"
            val json = JSONObject(resp)

            if (code in 200..299) {
                val token = json.optString("access_token", "")
                val userId = json.optJSONObject("user")?.optString("id", "") ?: ""
                if (token.isNotEmpty() && userId.isNotEmpty()) AuthResult(true, userId, token)
                else AuthResult(false, error = "Account created. Please log in.")
            } else {
                val msg = json.optString("error_description", json.optString("msg", "Authentication failed"))
                AuthResult(false, error = msg)
            }
        } catch (e: Exception) {
            AuthResult(false, error = e.message ?: "Network error")
        }
    }

    fun pushBackup(userId: String, token: String, profilesJson: String, settingsJson: String): Boolean {
        return try {
            val conn = (URL("$SUPABASE_URL/rest/v1/user_backups").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("apikey", SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $token")
                setRequestProperty("Content-Type", "application/json")
                setRequestProperty("Prefer", "resolution=merge-duplicates")
                doOutput = true
            }
            val body = JSONObject()
                .put("user_id", userId)
                .put("profiles_json", profilesJson)
                .put("settings_json", settingsJson)
                .toString()
            conn.outputStream.use { it.write(body.toByteArray()) }
            conn.responseCode in 200..299
        } catch (_: Exception) {
            false
        }
    }

    fun pullBackup(userId: String, token: String): BackupData? {
        return try {
            val url = "$SUPABASE_URL/rest/v1/user_backups?user_id=eq.$userId&select=profiles_json,settings_json"
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                setRequestProperty("apikey", SUPABASE_ANON_KEY)
                setRequestProperty("Authorization", "Bearer $token")
            }
            if (conn.responseCode !in 200..299) return null
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            if (arr.length() == 0) return null
            val obj = arr.getJSONObject(0)
            BackupData(obj.getString("profiles_json"), obj.getString("settings_json"))
        } catch (_: Exception) {
            null
        }
    }
}
