package ru.alexpro.mobile

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Call
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

object OfflineEngine {
    init { System.loadLibrary("alexlocal") }
    interface Output { fun onText(bytes:ByteArray) }
    external fun nativeGenerate(path:String,prompt:ByteArray,maxTokens:Int,threads:Int,callback:Output)
    external fun nativeWarm(path:String)
    external fun nativeStop()
    external fun nativeUnload()
}
class ModelDownload(context:Context){
    companion object {
        const val URL="https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"
        const val SHA="74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db"
    }
    private val dir=File(context.filesDir,"models").apply{mkdirs()}
    val model=File(dir,"qwen2.5-0.5b-q4km.gguf")
    private val tmp=File(dir,"qwen.part")
    private val client=OkHttpClient.Builder().connectTimeout(30,TimeUnit.SECONDS).readTimeout(90,TimeUnit.SECONDS).followSslRedirects(false).build()
    @Volatile private var running:Call?=null
    fun cancel(){running?.cancel()}
    val ready:Boolean get()=model.isFile && model.length()>400_000_000L
    suspend fun download(progress:(Int,String)->Unit)=withContext(Dispatchers.IO){
        if(ready)return@withContext
        require(dir.usableSpace>600_000_000L-tmp.length()){"Недостаточно свободного места"}
        var offset=tmp.length()
        val request=Request.Builder().url(URL).apply{if(offset>0)header("Range","bytes=$offset-")}.build()
        val call=client.newCall(request);running=call
        try{
            call.execute().use { r ->
                if(r.code==416 && offset>0){tmp.delete();error("Повторите загрузку")}
                check(r.isSuccessful){"Загрузка недоступна: HTTP ${r.code}"}
                if(r.code!=206){offset=0}
                else check(r.header("Content-Range")?.startsWith("bytes $offset-")==true){"Некорректное продолжение загрузки"}
                val body=r.body?:error("Пустой ответ")
                val total=if(body.contentLength()>0)offset+body.contentLength() else 491_000_000L
                require(total in 400_000_000L..600_000_000L){"Неверный размер файла"}
                body.byteStream().use{ input -> java.io.FileOutputStream(tmp,offset>0).use{ output ->
                    val b=ByteArray(65536);var count=offset;var last=-1
                    while(true){coroutineContext.ensureActive();val n=input.read(b);if(n<0)break;count+=n;check(count<=600_000_000L){"Файл слишком большой"};output.write(b,0,n);val pct=(count*100/total).toInt().coerceIn(0,99);if(pct!=last){last=pct;progress(pct,"Загрузка файлов")}}
                }}
            }
            progress(99,"Проверка файлов")
            val digest=MessageDigest.getInstance("SHA-256")
            tmp.inputStream().use{ input -> val b=ByteArray(65536);while(true){coroutineContext.ensureActive();val n=input.read(b);if(n<0)break;digest.update(b,0,n)}}
            val actual=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
            if(actual!=SHA){tmp.delete();error("Проверка файлов не пройдена. Повторите загрузку.")}
            check(tmp.renameTo(model)){"Не удалось сохранить файлы"}
            progress(100,"Готово")
        }finally{running=null}
    }
}
