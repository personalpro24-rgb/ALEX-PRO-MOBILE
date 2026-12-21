package ru.alexpro.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class GroqKeyStore(context: Context) {
    private val prefs = context.getSharedPreferences("alex_cloud_secret", Context.MODE_PRIVATE)
    private val alias = "alex_groq_aes"
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    fun read(): String? = runCatching {
        val encoded = prefs.getString("cipher", null) ?: return null
        val parts = encoded.split(":")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)).toString(Charsets.UTF_8)
    }.getOrNull()
    fun save(value: String) {
        require(value.startsWith("gsk_") && value.length in 12..256 && value.none { it.isWhitespace() }) { "Введите действительный ключ Groq (gsk_…)" }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val encoded = Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(c.doFinal(value.toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(prefs.edit().putString("cipher", encoded).commit()) { "Не удалось сохранить ключ" }
    }
    fun clear() { prefs.edit().remove("cipher").commit() }
}

internal class GroqEngine {
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build()
    @Volatile private var running: Call? = null
    fun stop() { running?.cancel() }
    private fun request(key: String, path: String) = Request.Builder()
        .url("https://api.groq.com/openai/v1/$path").header("Authorization", "Bearer $key")
    private fun checkResponse(response: Response) {
        if (!response.isSuccessful) error(when(response.code) {
            401 -> "Ключ Groq недействителен или просрочен"
            403 -> "Groq запретил доступ"
            429 -> "Достигнут лимит Groq. Попробуйте позже"
            400,404 -> "Модель или запрос не поддерживается Groq. Обновите список моделей"
            else -> "Groq недоступен: HTTP ${response.code}"
        })
    }
    fun models(key: String): List<String> = http.newCall(request(key, "models").build()).execute().use { r ->
        checkResponse(r)
        val items = JSONObject(r.body?.string() ?: error("Пустой ответ Groq")).getJSONArray("data")
        (0 until items.length()).map { items.getJSONObject(it) }.filter { it.optBoolean("active", true) }
            .map { it.getString("id") }.filter { isChatModel(it) }.distinct().sorted()
            .also { check(it.isNotEmpty()) { "Нет доступных текстовых моделей Groq" } }
    }
    fun stream(key: String, model: String, messages: JSONArray, max: Int, stopped: () -> Boolean, emit: (String) -> Unit) {
        val payload = JSONObject().put("model", model).put("messages", messages).put("stream", true)
            .put("temperature", 0.3).put("max_completion_tokens", max)
        val call = http.newCall(request(key, "chat/completions").post(payload.toString().toRequestBody("application/json".toMediaType())).build())
        running = call
        try {
            if (stopped()) { call.cancel(); return }
            call.execute().use { r ->
                checkResponse(r)
                val source = r.body?.source() ?: error("Пустой ответ Groq")
                var done = false
                while (!stopped()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.substring(5).trim()
                    if (data == "[DONE]") { done = true; break }
                    val json = JSONObject(data)
                    if (json.has("error")) error("Ошибка генерации Groq")
                    val delta = json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")
                    val content = delta?.optString("content").orEmpty()
                    if (content.isNotEmpty() && content != "null") emit(content)
                }
                check(done || stopped()) { "Поток Groq прерван" }
            }
        } finally { running = null }
    }
    companion object {
        fun isChatModel(id: String): Boolean {
            val s = id.lowercase()
            return listOf("whisper","tts","orpheus","guard","safeguard","moderation","embedding","rerank","audio","speech").none { s.contains(it) }
        }
        fun choose(models: List<String>, selected: String, fast: Boolean): String {
            if (selected.isNotBlank() && selected in models) return selected
            val order = if (fast) listOf("llama-3.1-8b-instant","openai/gpt-oss-20b","llama-3.3-70b-versatile","openai/gpt-oss-120b")
            else listOf("llama-3.3-70b-versatile","openai/gpt-oss-120b","openai/gpt-oss-20b","llama-3.1-8b-instant")
            return order.firstOrNull { it in models } ?: models.firstOrNull() ?: error("Нет доступных моделей")
        }
    }
}
