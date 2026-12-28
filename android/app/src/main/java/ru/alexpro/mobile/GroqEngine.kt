package ru.alexpro.mobile

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import java.util.UUID
import java.io.IOException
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
    private val transport = CloudTransport()
    private val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var lastNetwork: Network? = null
    private var preferredRoute: CloudRoute? = null
    @Synchronized private fun route(): CloudRoute {
        val network = runCatching { connectivity.activeNetwork }.getOrNull()
        if (network != lastNetwork) {
            transport.reset(); lastNetwork = network; preferredRoute = null
        }
        val caps = runCatching { connectivity.getNetworkCapabilities(network) }.getOrNull()
        return preferredRoute ?: if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) CloudRoute.COMPATIBLE else CloudRoute.NORMAL
    }
    @Synchronized private fun rememberRoute(route: CloudRoute, network: Network?) {
        if (network != null && network == lastNetwork && network == runCatching { connectivity.activeNetwork }.getOrNull())
            preferredRoute = route
    }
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
    private class CloudError(val code:Int, message:String):IllegalStateException(message)
    private fun checkResponse(response: Response) {
        if (response.isSuccessful) return
        val detail=runCatching{JSONObject(response.peekBody(4096).string()).optString("error")}.getOrDefault("")
        // Only show a bounded server error string, never raw headers or response data.
        val known=when(response.code){
            401 -> "Сессия истекла. Повторите подключение"
            403 -> "Облачный сервер запретил доступ"
            422 -> "Анонимная авторизация Supabase недоступна"
            409 -> "Предыдущий ответ ещё готовится"
            429 -> "Достигнут лимит запросов. Попробуйте позже"
            400 -> "Запрос не поддерживается"
            404 -> "Серверная функция alex-chat не найдена"
            else -> "Облачный сервер: HTTP ${response.code}"
        }
        throw CloudError(response.code, if(detail.isNotBlank()&&detail.length<=180&&detail.any{it in 'А'..'я'}) detail+" (HTTP "+response.code+")" else known)
    }
    @Synchronized private fun token(force: Boolean, route: CloudRoute, track: Boolean, stopped: () -> Boolean, progress: (String) -> Unit): String {
        val old = runCatching{sessions.read()}.getOrElse{error("Не удалось прочитать сохранённую сессию")}
        if (!force && old != null && old.optLong("expires_at_ms") > System.currentTimeMillis() + 60_000L)
            return old.getString("access_token")
        val refresh = old?.optString("refresh_token").orEmpty()
        val path = if (refresh.isBlank()) "/auth/v1/signup" else "/auth/v1/token?grant_type=refresh_token"
        val body = if (refresh.isBlank()) JSONObject() else JSONObject().put("refresh_token", refresh)
        // Do not create a new identity on refresh failures; preserve history.
        progress("Авторизация…")
        val trace = CloudTrace()
        val call = transport.client(route,true).newCall(request(path,body).newBuilder().tag(CloudTrace::class.java,trace).build())
        if (track) running = call
        if (stopped()) call.cancel()
        val next = try {
            call.execute().use { r ->
                checkResponse(r)
                val raw = r.body?.string() ?: error("Пустой ответ авторизации Supabase")
                runCatching { JSONObject(raw) }.getOrElse { error("Некорректный ответ авторизации Supabase") }
            }
        } catch (e: IOException) { throw CloudNetworkFailure(e,trace,route,auth=true) }
        check(next.optString("access_token").isNotBlank() && next.optString("refresh_token").isNotBlank()) {
            "Supabase не вернул токены сессии"
        }
        next.put("expires_at_ms", System.currentTimeMillis() + next.optLong("expires_in", 3600L)*1000L)
        progress("Сохранение сессии…")
        runCatching { sessions.save(next) }.getOrElse { error("Не удалось сохранить защищённую сессию") }
        return next.getString("access_token")
    }
    private fun open(payload: JSONObject, track:Boolean=true, short:Boolean=false,
                     stopped: () -> Boolean = {false}, route: CloudRoute = route(),
                     trace: CloudTrace = CloudTrace(), progress: (String) -> Unit = {}): Response {
        fun execute(force: Boolean): Response {
            val t = token(force,route,track,stopped,progress)
            progress("Ожидаю ответ…")
            val call = transport.client(route,short||!track).newCall(
                request("/functions/v1/alex-chat",payload,t).newBuilder().tag(CloudTrace::class.java,trace).build())
            if(track)running = call
            if (stopped()) call.cancel()
            return try { call.execute() } catch(e:IOException) { throw CloudNetworkFailure(e,trace,route) }
        }
        val first = execute(false)
        if (first.code != 401) return first
        first.close()
        if (stopped()) error("Генерация остановлена")
        return execute(true)
    }
    fun getMemory(): JSONObject = open(JSONObject().put("action","memory_get"),track=false).use { r -> checkResponse(r); JSONObject(r.body?.string() ?: "{}") }
    fun saveMemory(value: String, enabled: Boolean) {
        open(JSONObject().put("action","memory").put("memory",if(enabled)value else "__ALEX_MEMORY_DISABLED__"),track=false).use { r -> checkResponse(r); check(JSONObject(r.body?.string() ?: "{}").optBoolean("ok")) }
    }
    fun deleteChats(thread: String?) {
        val payload=JSONObject().put("action","delete")
        if(thread!=null)payload.put("thread_id",thread)
        open(payload,track=false).use{r->checkResponse(r);check(JSONObject(r.body?.string()?:"{}").optBoolean("ok")){"Сервер не подтвердил удаление"}}
    }
    private fun pause(stopped: () -> Boolean, millis:Long): Boolean {
        var left=millis
        while(left>0&&!stopped()){
            val step=minOf(left,100L)
            Thread.sleep(step)
            left-=step
        }
        return !stopped()
    }
    private fun requestStatus(id:String,thread:String,stopped:()->Boolean,route:CloudRoute):JSONObject? {
        return try{
            open(JSONObject().put("action","request_status").put("request_id",id).put("thread_id",thread),short=true,stopped=stopped,route=route).use { r ->
                if(!r.isSuccessful)null else JSONObject(r.body?.string()?:"{}")
            }
        }catch(e:Exception){null}
    }
    private fun streamOnce(payload:JSONObject, stopped:()->Boolean, route:CloudRoute, progress:(String)->Unit, emit:(String)->Unit) {
        val trace=CloudTrace()
        try {
        open(payload,stopped=stopped,route=route,trace=trace,progress=progress).use { r ->
            checkResponse(r)
            if(r.header("Content-Type").orEmpty().contains("application/json",ignoreCase=true)){
                val json=JSONObject(r.body?.string()?:error("Пустой ответ"))
                val answer=json.optString("answer")
                check(json.optBoolean("done")&&answer.isNotBlank()&&answer!="null"){"Сервер не подтвердил полный ответ"}
                if(!stopped())emit(answer)
                return
            }
            val source = r.body?.source() ?: error("Пустой ответ")
            var done = false
            while (!stopped()) {
                val line = source.readUtf8Line() ?: break
                if (!line.startsWith("data:")) continue
                val data = line.substring(5).trim()
                if(data.isEmpty())continue
                if(data=="[DONE]"){done=true;break}
                val json = JSONObject(data)
                if (json.has("error")) error(json.optString("error","Ответ прерван"))
                val delta = json.optString("delta").ifBlank{json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.optString("content").orEmpty()}
                if (delta.isNotEmpty() && delta != "null") emit(delta)
                if (json.optBoolean("done")) { done = true; break }
            }
            check(done || stopped()) { "Ответ прерван" }
        }
        } catch(e:CloudNetworkFailure) { throw e }
          catch(e:IOException) { throw CloudNetworkFailure(e,trace,route) }
    }
    fun stream(mode: String, thread: String, prompt: String, max: Int, voice: Boolean, stopped: () -> Boolean, progress: (String) -> Unit = {}, emit: (String) -> Unit) {
        var id=UUID.randomUUID().toString()
        val payload = JSONObject().put("action","chat").put("mode",mode).put("voice",voice).put("thread_id",thread)
            .put("prompt",prompt).put("max_tokens",max).put("response_format","json").put("request_id",id)
        var emitted=false
        var route=route()
        val network=runCatching { connectivity.activeNetwork }.getOrNull()
        progress("Подключаюсь…")
        try {
            for(attempt in 0..1){
                if(stopped())return
                try{
                    streamOnce(payload,stopped,route,progress){delta->emitted=true;emit(delta)}
                    if(!stopped())rememberRoute(route,network)
                    return
                }catch(e:Exception){
                    if(stopped())return
                    if(emitted||attempt==1||!isTransient(e))throw e
                    if(e is CloudNetworkFailure && e.auth && !e.safeBeforeSend)throw e
                    // A connection can break after the answer was saved. Ask the server first;
                    // a legacy server without request_status must not receive an ambiguous retry.
                    route=route.alternate()
                    transport.evict(route)
                    progress("Повторное подключение…")
                    if(!pause(stopped,350L))return
                    // Never re-send an ambiguous signup or refresh. A pre-send network
                    // failure is safe to retry, including for authorization.
                    if(e is CloudNetworkFailure && e.safeBeforeSend)continue
                    var state=requestStatus(id,thread,stopped,route)
                    for(poll in 0..1){
                        if(state?.optString("state")!="pending")break
                        if(!pause(stopped,1400L))return
                        state=requestStatus(id,thread,stopped,route)
                    }
                    if(stopped())return
                    when(state?.optString("state")){
                        "done"->{
                            val answer=state?.optString("answer").orEmpty()
                            if(answer.isNotBlank()&&answer!="null"){rememberRoute(route,network);emit(answer);return}
                            throw e
                        }
                        "missing"->Unit // replay same ID, never create a second turn
                        "failed"->{
                            id=UUID.randomUUID().toString()
                            payload.put("request_id",id)
                        }
                        else->{
                            // Do not blindly replay a possibly committed turn.
                            throw e
                        }
                    }
                }
            }
        } finally { running = null }
    }
    private fun isTransient(e:Exception):Boolean =
        (e is CloudNetworkFailure && !e.isTlsFailure) ||
            (e is CloudError && e.code in setOf(408,409,500,502,503,504))
    companion object {
        fun describe(e:Throwable):String = when(e){
            is CloudNetworkFailure -> {
                val kind=if(e.auth) "Авторизация" else "Связь с Supabase"
                val protocol=if(e.route==CloudRoute.COMPATIBLE) "HTTP/1.1" else "обычный режим"
                val reason=when {
                    e.isTlsFailure -> "ошибка защищённого соединения"
                    e.cause is java.net.UnknownHostException -> "DNS не разрешил адрес"
                    e.cause is java.net.SocketTimeoutException || e.cause is java.io.InterruptedIOException -> "тайм-аут"
                    else -> "соединение прервано"
                }
                "$kind: $reason ($protocol, этап: ${e.trace.stage})"
            }
            is java.net.UnknownHostException -> "Нет доступа к адресу Supabase. Проверьте интернет или VPN"
            is javax.net.ssl.SSLException -> "Ошибка защищённого соединения с Supabase"
            is java.net.SocketTimeoutException -> "Сервер Supabase не ответил вовремя"
            is java.net.ConnectException -> "Не удалось подключиться к Supabase"
            is java.io.InterruptedIOException -> "Истекло время ожидания ответа Supabase"
            is java.io.IOException -> "Соединение с Supabase прервалось. Проверьте интернет и повторите запрос"
            else -> e.message ?: "Не удалось получить ответ"
        }
        fun requestMode(label: String): String = when(label) {
            "Быстро" -> "fast"
            "Умно" -> "smart"
            else -> "auto"
        }
    }
}

