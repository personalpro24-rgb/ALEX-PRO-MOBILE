package ru.alexpro.mobile

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

internal enum class NeuralVoice(val title:String,val id:String,val sha:String){
    DENIS("Денис · мужской","denis","f0129d8cbd0fef7df16a101d0cd302b25a8fd8bbda7b11af885b1e9f3e974dcf"),
    IRINA("Ирина · женский","irina","c88536aaa9d823b20d1225e19759553bff546bc09cbf186d9d40919665be03bc");
    val base get()="https://huggingface.co/csukuangfj/vits-piper-ru_RU-$id-medium/resolve/main"
    val filename get()="ru_RU-$id-medium.onnx"
}

internal class NeuralSpeech(private val context:Context){
    private val dir=File(context.filesDir,"neural_voices_v1").apply{mkdirs()}
    private val mutex=Mutex()
    private val client=OkHttpClient.Builder().connectTimeout(30,TimeUnit.SECONDS).readTimeout(45,TimeUnit.SECONDS).build()
    private fun model(v:NeuralVoice)=File(dir,v.filename)
    fun ready(v:NeuralVoice)=model(v).isFile && model(v).length() in 60_000_000L..70_000_000L && File(dir,v.id+".verified").readTextOrEmpty()==v.sha
    private fun File.readTextOrEmpty()=runCatching{readText()}.getOrDefault("")
    private fun copyAssetFolder(path:String,dst:File){
        val children=context.assets.list(path).orEmpty()
        if(children.isEmpty()){dst.parentFile?.mkdirs();context.assets.open(path).use{input->dst.outputStream().use{input.copyTo(it)}}}
        else {dst.mkdirs();children.forEach{copyAssetFolder("$path/$it",File(dst,it))}}
    }
    private suspend fun prepare(v:NeuralVoice,progress:(String)->Unit){
        val assetsDir=File(dir,"espeak-ng-data")
        if(!File(dir,"espeak.ready").isFile){
            progress("Подготовка голоса…")
            assetsDir.deleteRecursively()
            copyAssetFolder("neural/espeak-ng-data",assetsDir)
            File(dir,"espeak.ready").writeText("1")
        }
        val tokens=File(dir,"${v.id}-tokens.txt")
        if(!tokens.isFile)context.assets.open("neural/${v.id}/tokens.txt").use{input->tokens.outputStream().use{input.copyTo(it)}}
        if(ready(v))return
        val tmp=File(dir,v.filename+".part")
        check(dir.usableSpace>80_000_000L-tmp.length()){"Недостаточно места для голоса"}
        var offset=tmp.length().takeIf{it in 1L..70_000_000L}?:0L
        val request=Request.Builder().url("${v.base}/${v.filename}").apply{if(offset>0)header("Range","bytes=$offset-")}.build()
        client.newCall(request).execute().use{response->
            if(response.code==416){tmp.delete();error("Повторите загрузку голоса")}
            check(response.isSuccessful){"Загрузка голоса недоступна (HTTP ${response.code})"}
            if(response.code!=206)offset=0
            else check(response.header("Content-Range")?.startsWith("bytes $offset-")==true){"Повторите загрузку"}
            val body=response.body?:error("Пустой ответ")
            val total=(offset+body.contentLength()).takeIf{it in 60_000_000L..70_000_000L}?:63_200_000L
            body.byteStream().use{input->java.io.FileOutputStream(tmp,offset>0).use{output->
                var done=offset
                var last=-1
                val buffer=ByteArray(65536)
                while(true){
                    coroutineContext.ensureActive()
                    val n=input.read(buffer);if(n<0)break
                    done+=n;check(done<75_000_000L){"Неверный размер голоса"}
                    output.write(buffer,0,n)
                    val pct=(done*100/total).toInt().coerceIn(0,99)
                    if(pct!=last){last=pct;progress("Загрузка голоса: $pct%")}
                }
            }}
        }
        progress("Проверка голоса…")
        val digest=MessageDigest.getInstance("SHA-256")
        tmp.inputStream().use{input->val b=ByteArray(65536);while(true){coroutineContext.ensureActive();val n=input.read(b);if(n<0)break;digest.update(b,0,n)}}
        val actual=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
        if(actual!=v.sha){tmp.delete();error("Проверка голоса не пройдена. Повторите загрузку.")}
        check(tmp.renameTo(model(v))){"Не удалось сохранить голос"}
        File(dir,v.id+".verified").writeText(v.sha)
    }
    suspend fun download(v:NeuralVoice,progress:(String)->Unit)=withContext(Dispatchers.IO){
        mutex.withLock{prepare(v,progress)}
    }
    suspend fun speak(v:NeuralVoice,chunks:List<String>,rate:Float,progress:(String)->Unit)=withContext(Dispatchers.IO){
        mutex.withLock{
            prepare(v,progress)
            coroutineContext.ensureActive()
            progress("Подготовка речи…")
            val cfg=OfflineTtsConfig(
                model=OfflineTtsModelConfig(
                    vits=OfflineTtsVitsModelConfig(
                        model=model(v).absolutePath,tokens=File(dir,"${v.id}-tokens.txt").absolutePath,
                        dataDir=File(dir,"espeak-ng-data").absolutePath,
                        noiseScale=.55f,noiseScaleW=.65f),
                    numThreads=2,debug=false,provider="cpu"),
                maxNumSentences=1,silenceScale=.2f)
            val tts=OfflineTts(config=cfg)
            try{
                for(chunk in chunks){
                    coroutineContext.ensureActive()
                    val audio=tts.generate(chunk,sid=0,speed=rate.coerceIn(.75f,1.15f))
                    coroutineContext.ensureActive()
                    progress("Говорю…")
                    play(audio.samples,audio.sampleRate)
                }
            }finally{tts.release()}
        }
    }
    private suspend fun play(samples:FloatArray,rate:Int){
        check(rate in 8000..48000 && samples.isNotEmpty()){"Не удалось создать речь"}
        val pcm=ShortArray(samples.size){(samples[it].coerceIn(-1f,1f)*32767f).roundToInt().toShort()}
        val min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val track=AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(maxOf(min,pcm.size*2)).build()
        try{
            check(track.state==AudioTrack.STATE_INITIALIZED||track.state==AudioTrack.STATE_NO_STATIC_DATA){"Голосовой выход недоступен"}
            check(track.write(pcm,0,pcm.size)==pcm.size){"Ошибка воспроизведения"}
            track.play()
            val until=android.os.SystemClock.elapsedRealtime()+pcm.size*1000L/rate+2500L
            while(track.playbackHeadPosition<pcm.size&&android.os.SystemClock.elapsedRealtime()<until){delay(35)}
        }finally{runCatching{track.stop()};track.release()}
    }
}
