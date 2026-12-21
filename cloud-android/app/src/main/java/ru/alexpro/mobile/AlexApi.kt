package ru.alexpro.mobile

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class AlexApi(context: Context) {
    private val prefs = context.getSharedPreferences("alex_cloud_session", Context.MODE_PRIVATE)
    private val client = OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(110, TimeUnit.SECONDS).callTimeout(130, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build()
    private val url = BuildConfig.SUPABASE_URL
    private val key = BuildConfig.SUPABASE_PUBLIC_KEY
    private val media = "application/json; charset=utf-8".toMediaType()

    private fun authCall(path: String, data: JSONObject): JSONObject {
        val req = Request.Builder().url(url + "/auth/v1/" + path)
            .header("apikey", key).post(data.toString().toRequestBody(media)).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) error("Авторизация недоступна (HTTP ${r.code})")
            return JSONObject(r.body?.string().orEmpty())
        }
    }

    @Synchronized private fun accessToken(force: Boolean = false): String {
        val access = prefs.getString("access", "").orEmpty()
        if (!force && access.isNotBlank() && prefs.getLong("expires", 0) > System.currentTimeMillis() + 60000) return access
        val refresh = prefs.getString("refresh", "").orEmpty()
        // Never silently create another identity when a refresh fails.
        val session = if (refresh.isNotBlank()) authCall("token?grant_type=refresh_token", JSONObject().put("refresh_token", refresh))
            else authCall("signup", JSONObject())
        val next = session.getString("access_token")
        val ok = prefs.edit().putString("access", next).putString("refresh", session.getString("refresh_token"))
            .putLong("expires", System.currentTimeMillis() + session.optLong("expires_in", 3600) * 1000).commit()
        if (!ok) error("Не удалось сохранить сессию")
        return next
    }

    private fun call(data: JSONObject): okhttp3.Response {
        fun execute(token: String) = client.newCall(Request.Builder().url(url + "/functions/v1/alex-chat")
            .header("apikey", key).header("Authorization", "Bearer $token")
            .post(data.toString().toRequestBody(media)).build()).execute()
        val first = execute(accessToken())
        if (first.code != 401) return first
        first.close()
        return execute(accessToken(true))
    }
    private fun failure(response: okhttp3.Response): Nothing {
        val message = runCatching { JSONObject(response.body?.string().orEmpty()).optString("error") }.getOrNull()
        error(message?.takeIf { it.isNotBlank() } ?: "Ошибка сервера HTTP ${response.code}")
    }
    private suspend fun json(data: JSONObject): JSONObject = withContext(Dispatchers.IO) {
        call(data).use { r ->
            if (!r.isSuccessful) failure(r)
            JSONObject(r.body?.string().orEmpty())
        }
    }
    suspend fun getState() = json(JSONObject().put("action", "state"))
    suspend fun saveMemory(memory: String) { json(JSONObject().put("action", "memory").put("memory", memory)) }
    suspend fun getModels(): List<String> {
        val a = json(JSONObject().put("action", "models")).getJSONArray("models")
        return (0 until a.length()).map { a.getString(it) }
    }
    suspend fun chat(model: String, threadId: String, prompt: String, onText: (String) -> Unit): String = withContext(Dispatchers.IO) {
        call(JSONObject().put("action", "chat").put("model", model).put("thread_id", threadId).put("prompt", prompt)).use { r ->
            if (!r.isSuccessful) failure(r)
            val source = r.body?.source() ?: error("Пустой ответ сервера")
            val answer = StringBuilder()
            var done = false
            while (!source.exhausted()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val chunk = JSONObject(line.substringAfter("data:").trim())
                if (chunk.has("error")) error(chunk.getString("error"))
                if (chunk.optBoolean("done")) { done = true; break }
                answer.append(chunk.optString("delta"))
                withContext(Dispatchers.Main) { onText(answer.toString()) }
            }
            if (!done || answer.isEmpty()) error("Ответ прерван")
            answer.toString()
        }
    }
}
