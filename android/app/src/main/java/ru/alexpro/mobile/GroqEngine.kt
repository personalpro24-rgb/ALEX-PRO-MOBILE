package ru.alexpro.mobile

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stores Supabase session tokens only. Provider credentials never enter the client. */
private class CloudSession(context: Context) {
    private val prefs = context.getSharedPreferences("alex_cloud_session", Context.MODE_PRIVATE)
    private val alias = "alex_supabase_session_aes"
    init {
        // Remove the obsolete credential from version 2.7 without reading it.
        context.getSharedPreferences("alex_cloud_secret", Context.MODE_PRIVATE).edit().clear().commit()
        runCatching { KeyStore.getInstance("AndroidKeyStore").apply { load(null); if (containsAlias("alex_groq_aes")) deleteEntry("alex_groq_aes") } }
    }
    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getKey(alias, null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    fun read(): JSONObject? {
        val encoded = prefs.getString("session", null) ?: return null
        val parts = encoded.split(":")
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
        return JSONObject(c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)).toString(Charsets.UTF_8))
    }
    fun save(session: JSONObject) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val encoded = Base64.encodeToString(c.iv, Base64.NO_WRAP) + ":" +
            Base64.encodeToString(c.doFinal(session.toString().toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        check(prefs.edit().putString("session", encoded).commit()) { "Не удалось сохранить сессию" }
    }
}

internal class GroqEngine(context: Context) {
    private val sessions = CloudSession(context)
    private val http = OkHttpClient.Builder().connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(100, TimeUnit.SECONDS).callTimeout(125, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private val media = "application/json; charset=utf-8".toMediaType()
    @Volatile private var running: Call? = null
    fun stop() { running?.cancel() }
    private fun request(path: String, data: JSONObject, token: String? = null): Request {
        val builder = Request.Builder().url(BuildConfig.SUPABASE_URL + path)
            .header("apikey", BuildConfig.SUPABASE_PUBLIC_KEY)
            .post(data.toString().toRequestBody(media))
        if (token != null) builder.header("Authorization", "Bearer $token")
        return builder.build()
    }
    private fun checkResponse(response: Response) {
        if (!response.isSuccessful) error(when(response.code) {
            401 -> "Сессия истекла. Повторите подключение"
            403 -> "Облачный сервер запретил доступ"
            422 -> "Авторизация облачного сервера недоступна"
            429 -> "Достигнут лимит запросов. Попробуйте позже"
            400,404 -> "Модель или запрос не поддерживается. Обновите список моделей"
            else -> "Облачный сервер недоступен: HTTP ${response.code}"
        })
    }
    @Synchronized private fun token(force: Boolean = false): String {
        val old = sessions.read()
        if (!force && old != null && old.optLong("expires_at_ms") > System.currentTimeMillis() + 60_000L)
            return old.getString("access_token")
        val refresh = old?.optString("refresh_token").orEmpty()
        val path = if (refresh.isBlank()) "/auth/v1/signup" else "/auth/v1/token?grant_type=refresh_token"
        val body = if (refresh.isBlank()) JSONObject() else JSONObject().put("refresh_token", refresh)
        // Do not create a new identity on refresh failures; preserve history.
        val next = http.newCall(request(path, body)).execute().use { r ->
            checkResponse(r); JSONObject(r.body?.string() ?: error("Пустая сессия"))
        }
        check(next.getString("access_token").isNotBlank() && next.getString("refresh_token").isNotBlank())
        next.put("expires_at_ms", System.currentTimeMillis() + next.optLong("expires_in", 3600L)*1000L)
        sessions.save(next)
        return next.getString("access_token")
    }
    private fun open(payload: JSONObject, stopped: () -> Boolean = {false}): Response {
        fun execute(force: Boolean): Response {
            val t = token(force)
            val call = http.newCall(request("/functions/v1/alex-chat", payload, t))
            running = call
            if (stopped()) call.cancel()
            return call.execute()
        }
        val first = execute(false)
        if (first.code != 401) return first
        first.close()
        if (stopped()) error("Генерация остановлена")
        return execute(true)
    }
    fun models(): List<String> = try {
        open(JSONObject().put("action","models")).use { r ->
            checkResponse(r)
            val items = JSONObject(r.body?.string() ?: error("Пустой ответ")).getJSONArray("models")
            (0 until items.length()).map { items.getString(it) }.filter { isChatModel(it) }.distinct().sorted()
                .also { check(it.isNotEmpty()) { "Нет доступных текстовых моделей" } }
        }
    } finally { running = null }
    fun stream(model: String, thread: String, prompt: String, max: Int, stopped: () -> Boolean, emit: (String) -> Unit) {
        val payload = JSONObject().put("action","chat").put("model",model).put("thread_id",thread)
            .put("prompt",prompt).put("max_tokens",max)
        try {
            if (stopped()) return
            open(payload,stopped).use { r ->
                checkResponse(r)
                val source = r.body?.source() ?: error("Пустой ответ")
                var done = false
                while (!stopped()) {
                    val line = source.readUtf8Line() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.substring(5).trim()
                    val json = JSONObject(data)
                    if (json.has("error")) error(json.optString("error","Ответ прерван"))
                    val delta = json.optString("delta")
                    if (delta.isNotEmpty() && delta != "null") emit(delta)
                    if (json.optBoolean("done")) { done = true; break }
                }
                check(done || stopped()) { "Поток облачной модели прерван" }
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
