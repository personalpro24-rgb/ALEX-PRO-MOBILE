package ru.alexpro.mobile

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsSupertonicModelConfig
import com.k2fsa.sherpa.onnx.GenerationConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.ReceiveChannel
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext
import kotlin.math.roundToInt

internal enum class NeuralVoice(val title:String,val sid:Int){
    F1("Женский 1",0),F2("Женский 2",1),F3("Женский 3",2),F4("Женский 4",3),F5("Женский 5",4),
    M1("Мужской 1",5),M2("Мужской 2",6),M3("Мужской 3",7),M4("Мужской 4",8),M5("Мужской 5",9);
    val id get()=name.lowercase(java.util.Locale.ROOT)
    companion object {
        fun fromId(id:String?):NeuralVoice=entries.firstOrNull{it.id==id}?:M1
    }
}
internal class NeuralSpeech(private val context:Context){
    private data class Part(val name:String,val size:Long,val sha:String)
    private val dir=File(context.filesDir,"supertonic_voices_v1").apply{mkdirs()}
    private val mutex=Mutex()
    private var cachedTts:OfflineTts?=null
    private val client=OkHttpClient.Builder().connectTimeout(30,TimeUnit.SECONDS).readTimeout(45,TimeUnit.SECONDS).build()
    private val manifest by lazy{JSONObject(context.assets.open("neural/manifest.json").bufferedReader().use{it.readText()})}
    private val parts by lazy{val a=manifest.getJSONArray("files");(0 until a.length()).map{val p=a.getJSONObject(it);Part(p.getString("name"),p.getLong("size"),p.getString("sha"))}}
    private val base by lazy{manifest.getString("base")}
    private fun verified(p:Part)=File(dir,p.name).length()==p.size&&runCatching{File(dir,p.name+".ok").readText()==p.sha}.getOrDefault(false)
    fun ready(v:NeuralVoice)=runCatching{parts.filter{it.name!="voice.bin"}.all{verified(it)} && runCatching{context.assets.open("neural/voice.bin").use{true}}.getOrDefault(false)}.getOrDefault(false)
    private fun path(name:String)=File(dir,name).absolutePath
    private suspend fun prepare(progress:(String)->Unit){
        val engineParts=parts.filter{it.name!="voice.bin"}
        val total=engineParts.sumOf{it.size}
        var completed=0L
        for(p in engineParts){
            coroutineContext.ensureActive()
            if(verified(p)){completed+=p.size;continue}
            val target=File(dir,p.name);val temp=File(dir,p.name+".part")
            var offset=temp.length().takeIf{it in 1L until p.size}?:0L
            check(dir.usableSpace>p.size-offset+4_000_000L){"Недостаточно места для голосов"}
            val req=Request.Builder().url(base+p.name).apply{if(offset>0)header("Range","bytes=$offset-")}.build()
            client.newCall(req).execute().use{r->
                if(r.code==416){temp.delete();error("Повторите загрузку")}
                check(r.isSuccessful){"Загрузка недоступна (HTTP ${r.code})"}
                if(r.code!=206)offset=0
                else check(r.header("Content-Range")?.startsWith("bytes $offset-")==true){"Повторите загрузку"}
                val body=r.body?:error("Пустой ответ")
                body.byteStream().use{input->java.io.FileOutputStream(temp,offset>0).use{output->
                    var bytes=offset;var last=-1;val b=ByteArray(65536)
                    while(true){coroutineContext.ensureActive();val n=input.read(b);if(n<0)break;bytes+=n;check(bytes<=p.size){"Неверный размер файла"};output.write(b,0,n);val pct=((completed+bytes)*100/total).toInt().coerceIn(0,99);if(pct!=last){last=pct;progress("Загрузка речевого движка: $pct%")}}
                }}
            }
            progress("Проверка движка…")
            val digest=MessageDigest.getInstance("SHA-256")
            temp.inputStream().use{input->val b=ByteArray(65536);while(true){coroutineContext.ensureActive();val n=input.read(b);if(n<0)break;digest.update(b,0,n)}}
            val sha=digest.digest().joinToString(""){"%02x".format(it.toInt() and 255)}
            if(sha!=p.sha||temp.length()!=p.size){temp.delete();error("Проверка файла не пройдена. Повторите загрузку.")}
            if(target.exists())target.delete()
            check(temp.renameTo(target)){"Не удалось сохранить файл"}
            File(dir,p.name+".ok").writeText(p.sha)
            completed+=p.size
        }
        progress("Речевой движок готов")
    }
    suspend fun download(v:NeuralVoice,progress:(String)->Unit)=withContext(Dispatchers.IO){mutex.withLock{prepare(progress)}}
    suspend fun preview(v:NeuralVoice)=withContext(Dispatchers.IO){
        val file=File(context.cacheDir,"alex-preview-${v.sid}.wav")
        context.assets.open("neural/preview-${v.sid}.wav").use{input->file.outputStream().use{input.copyTo(it)}}
        val player=MediaPlayer()
        try{
            player.setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            player.setDataSource(file.absolutePath);player.prepare();player.start()
            while(player.isPlaying){delay(40)}
        }finally{player.release()}
    }
    suspend fun close()=withContext(Dispatchers.IO){mutex.withLock{cachedTts?.release();cachedTts=null}}
    private suspend fun engine(v:NeuralVoice,progress:(String)->Unit):OfflineTts{
        cachedTts?.let{return it}
        prepare(progress)
        coroutineContext.ensureActive()
        progress("Подготовка голоса: ${v.title}…")
        val style=parts.first{it.name=="voice.bin"}
        if(!verified(style)){
            val target=File(dir,style.name)
            context.assets.open("neural/voice.bin").use{input->target.outputStream().use{input.copyTo(it)}}
            val sha=MessageDigest.getInstance("SHA-256").digest(target.readBytes()).joinToString(""){"%02x".format(it.toInt() and 255)}
            check(target.length()==style.size&&sha==style.sha){"Файл голоса повреждён"}
            File(dir,style.name+".ok").writeText(style.sha)
        }
        val config=OfflineTtsConfig(model=OfflineTtsModelConfig(
            supertonic=OfflineTtsSupertonicModelConfig(durationPredictor=path("duration_predictor.int8.onnx"),
                textEncoder=path("text_encoder.int8.onnx"),vectorEstimator=path("vector_estimator.int8.onnx"),
                vocoder=path("vocoder.int8.onnx"),ttsJson=path("tts.json"),unicodeIndexer=path("unicode_indexer.bin"),voiceStyle=path("voice.bin")),
            numThreads=Runtime.getRuntime().availableProcessors().coerceIn(2,4),debug=false,provider="cpu"),maxNumSentences=1,silenceScale=.12f)
        return OfflineTts(config=config).also{cachedTts=it}
    }
    suspend fun speak(v:NeuralVoice,chunks:List<String>,rate:Float,progress:(String)->Unit)=coroutineScope{
        val queue=Channel<String>(Channel.UNLIMITED)
        chunks.forEach{queue.trySend(it)}
        queue.close()
        speakStream(v,queue,rate,progress)
    }
    private data class SpeechAudio(val samples:FloatArray,val rate:Int)
    suspend fun speakStream(v:NeuralVoice,chunks:ReceiveChannel<String>,rate:Float,progress:(String)->Unit)=withContext(Dispatchers.IO){
        mutex.withLock{
            val tts=engine(v,progress)
            coroutineScope{
                val audioQueue=Channel<SpeechAudio>(1)
                val producer=launch{
                    try{
                        val job=coroutineContext[Job]
                        for(chunk in chunks){
                            coroutineContext.ensureActive()
                            val audio=tts.generateWithConfigAndCallback(chunk,GenerationConfig(sid=v.sid,speed=rate.coerceIn(.75f,1.15f),numSteps=6,extra=mapOf("lang" to "ru"))){if(job?.isActive!=false)1 else 0}
                            coroutineContext.ensureActive()
                            audioQueue.send(SpeechAudio(audio.samples,audio.sampleRate))
                        }
                    }finally{audioQueue.close()}
                }
                try{
                    for(audio in audioQueue){
                        progress("Говорю: ${v.title}…")
                        play(audio.samples,audio.rate)
                    }
                }finally{producer.cancel();audioQueue.cancel()}
            }
        }
    }
    private suspend fun play(samples:FloatArray,rate:Int){
        check(rate in 8000..48000 && samples.isNotEmpty()){"Не удалось создать речь"}
        val pcm=ShortArray(samples.size){(samples[it].coerceIn(-1f,1f)*32767f).roundToInt().toShort()}
        val min=AudioTrack.getMinBufferSize(rate,AudioFormat.CHANNEL_OUT_MONO,AudioFormat.ENCODING_PCM_16BIT)
        val track=AudioTrack.Builder().setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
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
