package ru.alexpro.mobile

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.os.Bundle
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ReceiveChannel
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class FastRussianSpeech(context:Context){
    private val app=context.applicationContext
    private val initialized=CompletableDeferred<Boolean>()
    private var tts:TextToSpeech?=null
    private var selected=false
    @Volatile private var pending:CompletableDeferred<Boolean>?=null
    @Volatile private var currentId:String?=null
    private var closed=false
    private val speechMutex=Mutex()
    private fun create(){
        if(tts!=null||closed)return
        tts=TextToSpeech(app){status->initialized.complete(status==TextToSpeech.SUCCESS)}
    }
    suspend fun prepare():Boolean=withContext(Dispatchers.Main){
        create()
        if(withTimeoutOrNull(6000){initialized.await()}!=true)return@withContext false
        val engine=tts?:return@withContext false
        if(!selected){
            val locale=Locale("ru","RU")
            val local=engine.voices.orEmpty().filter{it.locale.language=="ru"&&!it.isNetworkConnectionRequired&&!it.features.orEmpty().contains(TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED)}
                .sortedWith(compareByDescending<android.speech.tts.Voice>{it.quality}.thenBy{it.latency}).firstOrNull()
            if(local==null||engine.setVoice(local)!=TextToSpeech.SUCCESS)return@withContext false
            selected=true
            engine.setOnUtteranceProgressListener(object:UtteranceProgressListener(){
                override fun onStart(id:String?){}
                override fun onDone(id:String?){if(id==currentId)pending?.complete(true)}
                @Deprecated("Deprecated in Java") override fun onError(id:String?){if(id==currentId)pending?.complete(false)}
                override fun onStop(id:String?,interrupted:Boolean){if(id==currentId)pending?.complete(false)}
            })
        }
        true
    }
    suspend fun speak(chunks:ReceiveChannel<String>,rate:Float,onSpeaking:()->Unit){
        withContext(Dispatchers.Main){speechMutex.withLock{
            check(prepare()){"Русский быстрый голос не установлен"}
            val engine=tts?:error("Голос недоступен")
            engine.setSpeechRate(rate)
            try{
                for(chunk in chunks){
                    ensureActive()
                    val id=UUID.randomUUID().toString()
                    val done=CompletableDeferred<Boolean>()
                    currentId=id;pending=done
                    onSpeaking()
                    check(engine.speak(chunk,TextToSpeech.QUEUE_FLUSH,Bundle(),id)==TextToSpeech.SUCCESS){"Ошибка быстрого голоса"}
                    check(withTimeoutOrNull(45000){done.await()}==true){"Не удалось озвучить фразу"}
                }
            }finally{engine.stop();pending=null;currentId=null}
        }}
    }
    fun stop(){tts?.stop();pending?.complete(false)}
    fun close(){closed=true;stop();tts?.shutdown();tts=null}
}
