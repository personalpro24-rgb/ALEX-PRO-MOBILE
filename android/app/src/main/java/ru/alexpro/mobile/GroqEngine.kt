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
import okhttp3.HttpUrl.Companion.toHttpUrl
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
        return preferredRoute ?: CloudRoute.initial(caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
            caps?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true)
    }
    @Synchronized private fun rememberRoute(route: CloudRoute, network: Network?) {
        if (network != null && network == lastNetwork && network == runCatching { connectivity.activeNetwork }.getOrNull())
            preferredRoute = route
    }
    private val media = "application/json; charset=utf-8".toMediaType()
    @Volatile private var running: Call? = null
    fun stop() { running?.cancel() }
    private fun request(route: CloudRoute, path: String, data: JSONObject, token: String? = null): Request {
        val builder = Request.Builder().url(route.url(path))
            .header("apikey", BuildConfig.SUPABASE_PUBLIC_KEY)
            .header("Accept", "application/json")
            .header("Accept-Encoding", "identity")
            .header("Cache-Control", "no-store")
            .post(data.toString().toRequestBody(media))
        if (token != null) builder.header("Authorization", "Bearer $token")
        return builder.build()
    }
    private class CloudError(val code:Int, message:String):IllegalStateException(message)
    private class CloudAuthError(cause: Throwable):IllegalStateException("Не удалось подтвердить авторизацию. Сессия сохранена; повторите позже.", cause)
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
        fun authenticate(authRoute: CloudRoute): JSONObject {
            val trace = CloudTrace()
            val call = transport.auth(authRoute).newCall(request(authRoute,path,body).newBuilder().tag(CloudTrace::class.java,trace).build())
            if (track) running = call
            if (stopped()) call.cancel()
            return try {
            call.execute().use { r ->
                checkResponse(r)
                val raw = r.body?.string() ?: error("Пустой ответ авторизации Supabase")
                runCatching { JSONObject(raw) }.getOrElse { error("Некорректный ответ авторизации Supabase") }
            }
            } catch (e: IOException) { throw CloudNetworkFailure(e,trace,authRoute,auth=true) }
              catch (e: CloudError) { throw CloudAuthError(e) }
        }
        val next = try { authenticate(CloudAuthPolicy.first) }
        catch (e: CloudNetworkFailure) {
            // Auth POSTs are not idempotent. Never replay if headers/body could
            // already have reached the server, or on TLS/cancellation errors.
            if (!CloudAuthPolicy.canFallback(e,stopped())) throw e
            transport.evict(CloudAuthPolicy.fallback)
            authenticate(CloudAuthPolicy.fallback)
        }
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
            progress(if (route == CloudRoute.GATEWAY) "Ожидаю ответ через шлюз…" else "Ожидаю ответ…")
            val call = transport.client(route,short||!track).newCall(
                request(route,"/functions/v1/alex-chat",payload,t).newBuilder().tag(CloudTrace::class.java,trace).build())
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
    private fun <T> auxiliary(payload: JSONObject, readOnly: Boolean, decode: (Response) -> T): T {
        var selected=route()
        val network=runCatching { connectivity.activeNetwork }.getOrNull()
        for(attempt in 0..1){
            val trace=CloudTrace()
            try {
                val value=open(payload,track=false,route=selected,trace=trace).use { r ->
                    checkResponse(r); decode(r)
                }
                rememberRoute(selected,network)
                return value
            } catch(e: Exception) {
                val failure=if(e is IOException && e !is CloudNetworkFailure) CloudNetworkFailure(e,trace,selected) else e
                val safelyRepeat=if(failure is CloudNetworkFailure && failure.auth) false
                    else readOnly || (failure is CloudNetworkFailure && failure.safeBeforeSend)
                if(attempt!=0 || !safelyRepeat || !isTransient(failure))throw failure
                selected=selected.alternate()
                transport.evict(selected)
            }
        }
        error("Нет подключения")
    }
    fun getMemory(): JSONObject = auxiliary(JSONObject().put("action","memory_get"),true) { r ->
        JSONObject(r.body?.string() ?: "{}")
    }
    fun saveMemory(value: String, enabled: Boolean) {
        auxiliary(JSONObject().put("action","memory").put("memory",if(enabled)value else "__ALEX_MEMORY_DISABLED__"),false) { r ->
            check(JSONObject(r.body?.string() ?: "{}").optBoolean("ok"))
        }
    }
    fun deleteChats(thread: String?) {
        val payload=JSONObject().put("action","delete")
        if(thread!=null)payload.put("thread_id",thread)
        auxiliary(payload,false) { r ->
            check(JSONObject(r.body?.string() ?: "{}").optBoolean("ok")){"Сервер не подтвердил удаление"}
        }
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
    // Distinct PostgREST GET endpoint on the selected fixed HTTPS origin; the same user token.
    // It may only read the authenticated user's exact request, never generate a reply.
    private fun recoveryStatus(id:String,thread:String,stopped:()->Boolean,route:CloudRoute):JSONObject? {
        val trace=CloudTrace()
        val path=route.url("/rest/v1/rpc/alex_chat_recover").toHttpUrl().newBuilder()
            .addQueryParameter("p_request",id).addQueryParameter("p_thread",thread).build()
        fun execute(force:Boolean):Response {
            val t=token(force,route,true,stopped,{})
            val req=Request.Builder().url(path).get()
                .header("apikey",BuildConfig.SUPABASE_PUBLIC_KEY).header("Authorization","Bearer $t")
                .header("Accept","application/json").header("Accept-Encoding","identity").header("Cache-Control","no-store")
                .tag(CloudTrace::class.java,trace).build()
            val call=transport.client(route,true).newCall(req)
            call.timeout().timeout(8,TimeUnit.SECONDS)
            running=call
            if(stopped())call.cancel()
            return call.execute()
        }
        try {
            var response=execute(false)
            if(response.code==401){response.close();if(stopped())return null;response=execute(true)}
            response.use { r ->
                if(r.isSuccessful) return JSONObject(r.body?.string() ?: throw IOException("Empty recovery status"))
                // Compatibility with deployments that have not installed the read-only RPC.
                if(r.code !in setOf(400,403,404,405))return null
            }
        } catch(e:javax.net.ssl.SSLException){throw e}
          catch(e:CloudNetworkFailure){if(e.isTlsFailure||e.auth)throw e;return null}
          catch(e:CloudAuthError){throw e}
          catch(e:Exception){return null}
        return edgeStatus(id,thread,stopped,route)
    }
    private fun edgeStatus(id:String,thread:String,stopped:()->Boolean,route:CloudRoute):JSONObject? {
        return try{
            open(JSONObject().put("action","request_status").put("request_id",id).put("thread_id",thread),short=true,stopped=stopped,route=route).use { r ->
                if(!r.isSuccessful)null else JSONObject(r.body?.string()?:"{}")
            }
        }catch(e:CloudNetworkFailure){if(e.isTlsFailure||e.auth)throw e;null}
         catch(e:CloudAuthError){throw e}
         catch(e:javax.net.ssl.SSLException){throw e}
         catch(e:Exception){null}
    }
    private fun responseOnce(payload:JSONObject, stopped:()->Boolean, route:CloudRoute, progress:(String)->Unit):String? {
        val trace=CloudTrace()
        try {
            open(payload,stopped=stopped,route=route,trace=trace,progress=progress).use { r ->
                checkResponse(r)
                progress("Получаю ответ…")
                return CloudReply.decode(r,stopped)
            }
        } catch(e:CloudNetworkFailure) { throw e }
          catch(e:IOException) { throw CloudNetworkFailure(e,trace,route) }
    }
    fun stream(mode: String, thread: String, prompt: String, max: Int, voice: Boolean, stopped: () -> Boolean, progress: (String) -> Unit = {}, emit: (String) -> Unit) {
        val id=UUID.randomUUID().toString()
        val payload = JSONObject().put("action","chat").put("mode",mode).put("voice",voice).put("thread_id",thread)
            .put("prompt",prompt).put("max_tokens",max).put("response_format","json").put("request_id",id)
        var route=route()
        val network=runCatching { connectivity.activeNetwork }.getOrNull()
        progress("Подключаюсь…")
        try {
            for(attempt in 0..1){
                if(stopped())return
                try{
                    val answer=responseOnce(payload,stopped,route,progress)
                    if(!stopped()&&answer!=null){rememberRoute(route,network);emit(answer)}
                    return
                }catch(e:Exception){
                    if(stopped())return
                    if(!isTransient(e))throw e
                    if(e is CloudNetworkFailure && e.auth)throw e
                    route=route.alternate()
                    transport.evict(route)
                    if(e is CloudNetworkFailure && e.safeBeforeSend && attempt==0){
                        progress("Повторное подключение…")
                        continue
                    }
                    // Even after the last generation attempt, recover the saved reply first.
                    // Never generate with a second request ID.
                    progress("Восстанавливаю сохранённый ответ…")
                    val policy=CloudRecoveryPolicy(attempt==0)
                    var replay=false
                    for(poll in 0..5){
                        if(stopped())return
                        if(poll>0&&!pause(stopped,if(policy.sawPending)2200L else 500L))return
                        val state=recoveryStatus(id,thread,stopped,route)
                        if(stopped())return
                        val kind=state?.optString("state")
                        if(policy.observe(kind)){replay=true;break}
                        when(kind){
                            "done"->{
                                val answer=CloudReply.completed(state)
                                if(answer!=null){rememberRoute(route,network);emit(answer);return}
                            }
                            "pending"->progress("Сервер готовит ответ…")
                            "failed","closed","conflict"->throw e
                        }
                        // A read-only recovery can be attempted on either transport,
                        // even when the generation response used the other one.
                        // A reachable route reporting pending stays selected. Switch only on
                        // an inconclusive transport read, not on a valid request state.
                        if(kind.isNullOrBlank()){
                            route=route.alternate()
                            transport.evict(route)
                        }
                    }
                    if(replay)continue
                    throw e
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
                val protocol=when(e.route){CloudRoute.GATEWAY -> "резервный HTTPS-шлюз"; CloudRoute.COMPATIBLE -> "HTTP/1.1"; CloudRoute.NORMAL -> "обычный режим"}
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


