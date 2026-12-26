package com.example.a13assistant

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object GeminiGateway {
    private const val PREFS = "amir_gemini_config"
    private const val CONFIG = "encrypted_config"
    private const val ALIAS = "AIAmirGeminiConfigKey"

    data class Settings(val endpoint: String, val token: String)

    fun save(context: Context, endpoint: String, token: String) {
        require(endpoint.startsWith("https://")) { "آدرس سرور باید با https شروع شود." }
        require(token.length >= 24) { "کلید دسترسی سرور معتبر نیست." }
        val normalized = endpoint.trim().trimEnd('/')
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal("$normalized\n$token".toByteArray(Charsets.UTF_8))
        val packed = Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(encrypted, Base64.NO_WRAP)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(CONFIG, packed).apply()
    }

    fun load(context: Context): Settings? {
        val packed = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CONFIG, null) ?: return null
        return try {
            val parts = packed.split(":", limit = 2)
            if (parts.size != 2) return null
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val encrypted = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            val values = String(cipher.doFinal(encrypted), Charsets.UTF_8).split("\n", limit = 2)
            if (values.size != 2) null else Settings(values[0], values[1])
        } catch (_: Exception) { null }
    }

    fun chat(context: Context, history: List<Pair<String, String>>): String {
        val settings = load(context) ?: throw IllegalStateException("اتصال Gemini هنوز تنظیم نشده است.")
        val messages = JSONArray()
        history.takeLast(12).forEach { (role, text) ->
            if (text.isNotBlank()) {
                messages.put(JSONObject().put("role", if (role == "امیر") "model" else "user").put("text", text.take(6000)))
            }
        }
        val body = JSONObject()
            .put("systemInstruction", "تو دستیار فارسی‌زبان AI Amir هستی. دقیق، مفید و مؤدب پاسخ بده. اگر مطمئن نیستی، صادقانه بگو.")
            .put("messages", messages)
        val connection = (URL(settings.endpoint + "/v1/chat").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15000
            readTimeout = 60000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
            setRequestProperty("Authorization", "Bearer ${settings.token}")
        }
        return try {
            connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) throw IllegalStateException("خطای سرور ($code): " + JSONObject(response).optString("error", "درخواست ناموفق بود."))
            JSONObject(response).optString("answer").takeIf { it.isNotBlank() }
                ?: throw IllegalStateException("پاسخی از Gemini دریافت نشد.")
        } finally { connection.disconnect() }
    }

    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(
            ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true).build())
        return generator.generateKey()
    }
}
