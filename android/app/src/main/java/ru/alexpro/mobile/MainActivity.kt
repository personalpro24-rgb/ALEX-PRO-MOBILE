package ru.alexpro.mobile

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.RecognitionListener
import android.speech.SpeechRecognizer
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import java.util.concurrent.atomic.AtomicBoolean
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.text.BreakIterator
import java.util.UUID
import kotlin.math.*

private val space=Color(0xFF060813)
private val surface=Color(0xFF111529)
private val blue=Color(0xFF38CAFF)
private val purple=Color(0xFF9B64FF)
private val sub=Color(0xFF9DA8C6)
private data class Entry(val role:String,val text:String)
private data class LocalThread(val id:String,val title:String,val entries:List<Entry>)

class MainActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{AlexApp()}}
}
private class History(context:Context){
    private val prefs=context.getSharedPreferences("alex_offline_history",Context.MODE_PRIVATE)
    fun read():List<LocalThread> = runCatching{
        val arr=JSONArray(prefs.getString("chats","[]"));(0 until arr.length()).map{ i ->
            val t=arr.getJSONObject(i);val e=t.getJSONArray("entries")
            LocalThread(t.getString("id"),t.getString("title"),(0 until e.length()).map{j->val m=e.getJSONObject(j);Entry(m.getString("role"),m.getString("text"))})
        }
    }.getOrDefault(emptyList())
    fun pending(): Set<String> = prefs.getStringSet("pending_deletes",emptySet()).orEmpty().toSet()
    fun save(all:List<LocalThread>,pending:Set<String> = pending()){val a=JSONArray();all.forEach{t->val es=JSONArray();t.entries.forEach{es.put(JSONObject().put("role",it.role).put("text",it.text))};a.put(JSONObject().put("id",t.id).put("title",t.title).put("entries",es))};prefs.edit().putString("chats",a.toString()).putStringSet("pending_deletes",pending.toSet()).apply()}
}
@Composable private fun Brand(){
    Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){
        Canvas(Modifier.size(35.dp)){
            val p=Path().apply{moveTo(size.width*.12f,size.height*.87f);lineTo(size.width*.50f,size.height*.12f);lineTo(size.width*.88f,size.height*.87f);lineTo(size.width*.64f,size.height*.87f);lineTo(size.width*.50f,size.height*.58f);lineTo(size.width*.36f,size.height*.87f);close()}
            drawPath(p,Brush.linearGradient(listOf(purple,blue),start=Offset(0f,size.height),end=Offset(size.width,0f)))
        }
        Text("ALEX PRO",fontWeight=FontWeight.Bold,fontSize=23.sp,letterSpacing=1.sp)
    }
}
@Composable private fun Orb(active:Boolean,modifier:Modifier=Modifier){
    val anim=rememberInfiniteTransition(label="orb")
    val phase by anim.animateFloat(0f,1f,infiniteRepeatable(tween(if(active)1800 else 5200,easing=LinearEasing),RepeatMode.Restart),label="orbit")
    Canvas(modifier){
        val c=center;val radius=min(size.width,size.height)*.32f;val pulse=1f+if(active) .045f*sin(phase*2f*PI.toFloat()) else .015f*sin(phase*2f*PI.toFloat())
        for(i in 0..55){val x=((i*73+17)%997)/997f*size.width;val y=((i*139+31)%991)/991f*size.height;drawCircle(if(i%4==0)blue.copy(alpha=.45f) else Color.White.copy(alpha=.15f),if(i%6==0)1.8.dp.toPx() else .7.dp.toPx(),Offset(x,y))}
        drawCircle(Brush.radialGradient(listOf(purple.copy(alpha=.30f),blue.copy(alpha=.08f),Color.Transparent),c,radius*1.65f),radius*1.65f,c)
        val r=radius*pulse
        drawCircle(Brush.radialGradient(listOf(Color(0xFF3B5EED),Color(0xFF111D57),Color(0xFF130B3A),Color(0xFF8F3DEB)),Offset(c.x-r*.34f,c.y-r*.45f),r*1.7f),r,c)
        drawCircle(Brush.sweepGradient(listOf(blue,purple,Color(0xFFB05AFF),blue),c),r,c,style=Stroke(2.5.dp.toPx()))
        for(j in 0..5){
            val lat=(j-2.5f)*r*.23f
            val path=Path()
            for(i in 0..80){val x=(i/80f*2-1)*r*.93f;val y=lat*cos(x/r*1.4f)+sin(x/r*5+phase*6.28f+j)*r*.07f
                if(x*x+y*y<r*r){if(i==0)path.moveTo(c.x+x,c.y+y)else path.lineTo(c.x+x,c.y+y)}}
            drawPath(path,blue.copy(alpha=.14f),style=Stroke(1.dp.toPx()))
        }
        for(i in 0..26){val a=(i*2.39996f+phase*.6f);val d=r*(.18f+.70f*((i*61)%97)/97f);val point=c+Offset(cos(a)*d,sin(a)*d);drawCircle(if(i%3==0)purple else blue.copy(alpha=.6f),1.2.dp.toPx(),point)}
        drawCircle(Brush.radialGradient(listOf(Color.White.copy(alpha=.26f),Color.Transparent),Offset(c.x-r*.33f,c.y-r*.47f),r*.62f),r*.62f,Offset(c.x-r*.33f,c.y-r*.47f))
    }
}
@Composable private fun Wave(active:Boolean){
    val t=rememberInfiniteTransition(label="wave")
    val v by t.animateFloat(0f,6.283f,infiniteRepeatable(tween(1100,easing=LinearEasing)),label="wave")
    Canvas(Modifier.width(180.dp).height(42.dp)){
        for(i in 0..20){val x=size.width*i/20;val factor=1f-abs(i-10)/11f;val h=size.height*(if(active) (.18f+.72f*abs(sin(v+i*.66f)))*factor else .12f+.2f*factor);drawLine(Brush.verticalGradient(listOf(blue,purple)),Offset(x,center.y-h/2),Offset(x,center.y+h/2),3.dp.toPx(),StrokeCap.Round)}
    }
}
private val promptIdeas=listOf(
    "Расскажи интересный факт.", "Как быстрее выучить новое?", "Придумай идею для ужина.",
    "Почему небо голубое?", "Посоветуй занятие на выходные.", "Как составить план на день?",
    "Как лучше запоминать информацию?", "Расскажи короткую историю.", "Объясни, что такое искусственный интеллект.",
    "Как организовать рабочее место?", "Придумай загадку.", "Как начать изучать английский?",
    "Как устроена Солнечная система?", "Подскажи идею для подарка.", "Как написать красивое поздравление?",
    "Расскажи о необычных животных.", "Как сэкономить время?", "Придумай название для проекта.",
    "Как работает интернет?", "Объясни, почему идёт снег.", "Как придумать хороший рассказ?",
    "Посоветуй простой рецепт.", "Что интересного можно сделать дома?", "Как научиться рисовать?"
)
private fun speechChunks(raw:String):List<String>{
    val cleaned=RussianSpeech.normalize(raw
        .replace(Regex("""(?is)```.*?```""")," Фрагмент кода. ")
        .replace(Regex("""\[([^\]]+)]\(https?://[^)]+\)"""),"$1")
        .replace(Regex("""https?://\S+"""),"ссылка")
        .replace(Regex("""(?m)^\s*[-*•]\s+"""),"")
        .replace(Regex("""(?m)^\s*#{1,6}\s*"""),"")
        .replace(Regex("""[*_\x60~]+"""),"")
        .replace(Regex("""[\p{IsHan}]+""")," ")
        .replace(Regex("""(?iu)(?<![\p{L}\p{N}])(?:alex\s*pro|алекс\s*пр[оа])(?:\u0301)?(?![\p{L}\p{N}])[.!?]?"""),"Алекс. Про!")
        .replace(Regex("""[\n\r]+"""),". ")
        .replace(Regex("""([.!?])\s*\.+"""),"$1 ")
        .replace(Regex("""\s+""")," ").trim())
    if(cleaned.isBlank())return emptyList()
    val iterator=BreakIterator.getSentenceInstance(Locale("ru","RU"))
    iterator.setText(cleaned)
    val chunks=mutableListOf<String>()
    var start=iterator.first()
    var end=iterator.next()
    while(end!=BreakIterator.DONE){
        var sentence=cleaned.substring(start,end).trim()
        while(sentence.length>100){
            val cut=sentence.lastIndexOf(' ',100).takeIf{it>45}?:100
            chunks.add(sentence.substring(0,cut).trim())
            sentence=sentence.substring(cut).trim()
        }
        if(sentence.isNotBlank())chunks.add(sentence)
        start=end;end=iterator.next()
    }
    return chunks
}
@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AlexApp(){
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val updater=remember{AlexUpdater(context)}
    val updatePrefs=remember{context.getSharedPreferences("alex_updates",Context.MODE_PRIVATE)}
    var autoUpdate by remember{mutableStateOf(updatePrefs.getBoolean("auto",true))}
    var updateBusy by remember{mutableStateOf(false)}
    var updateProgress by remember{mutableIntStateOf(-1)}
    var updateText by remember{mutableStateOf("")}
    var updateFile by remember{mutableStateOf<java.io.File?>(null)}
    var availableUpdate by remember{mutableStateOf<MobileUpdate?>(null)}
    var updateDialog by remember{mutableStateOf(false)}
    val appVersion=remember{context.packageManager.getPackageInfo(context.packageName,0).versionName ?: "2.9.2"}
    fun checkUpdates(manual:Boolean=false){
        if(updateBusy)return
        updateBusy=true
        updateProgress=-1
        updateText="Проверка обновлений…"
        scope.launch{
            try{
                val u=updater.checkPublic()
                availableUpdate=u
                if(u==null){updateText="Установлена последняя версия";updateFile=null}
                else{
                    updateProgress=0
                    updateText="Загрузка ALEX PRO "+u.version
                    updateFile=updater.download(u){updateProgress=it}
                    updateText="Обновление готово к установке"
                    updateDialog=true
                }
            }catch(e:CancellationException){throw e}
            catch(e:Exception){updateText=e.message?:"Не удалось проверить обновления";if(manual)updateDialog=true}
            finally{updateBusy=false}
        }
    }
    fun installUpdate(){
        val file=updateFile ?: return
        try{updater.install(context,file);updateDialog=false}
        catch(e:Exception){updateText=e.message?:"Не удалось открыть установку";updateDialog=true}
    }
    LaunchedEffect(Unit){if(autoUpdate)checkUpdates()}
    val store=remember{History(context)}
    var chats by remember{mutableStateOf(store.read())}
    var chatId by remember{mutableStateOf("")}
    var tab by remember{mutableIntStateOf(0)}
    val suggestionDeck=remember{promptIdeas.shuffled().toMutableList()}
    var suggestions by remember{mutableStateOf(suggestionDeck.take(4))}
    fun nextSuggestions(){
        val old=suggestions.toSet()
        if(suggestionDeck.size<4){suggestionDeck.clear();suggestionDeck.addAll(promptIdeas.shuffled())}
        val next=suggestionDeck.filterNot{it in old}.take(4)
        suggestionDeck.removeAll(next.toSet())
        suggestions=if(next.isEmpty())promptIdeas.shuffled().take(4) else next
    }
    var status by remember{mutableStateOf("")}
    var generating by remember{mutableStateOf(false)}
    var partial by remember{mutableStateOf("")}
    var input by remember{mutableStateOf("")}
    val cloudPrefs=remember{context.getSharedPreferences("alex_cloud",Context.MODE_PRIVATE)}
    val groq=remember{GroqEngine(context)}
    var memoryOpen by remember{mutableStateOf(false)}
    var memoryText by remember{mutableStateOf("")}
    var memoryEnabled by remember{mutableStateOf(true)}
    var memoryBusy by remember{mutableStateOf(false)}
    var memoryStatus by remember{mutableStateOf("")}
    var mode by remember{mutableStateOf(cloudPrefs.getString("speed","Авто") ?: "Авто")}
    val stopped=remember{AtomicBoolean(false)}
    fun chooseMode(value:String){mode=value;cloudPrefs.edit().putString("speed",value).apply()}
    // Remove only the two obsolete model files; retain chats, voices and session.
    LaunchedEffect(Unit){
        cloudPrefs.edit().remove("provider").remove("model").apply()
        withContext(Dispatchers.IO){
            val dir=java.io.File(context.filesDir,"models")
            listOf("qwen2.5-0.5b-q4km.gguf","qwen.part").forEach{ name -> runCatching{java.io.File(dir,name).delete()} }
        }
    }
    fun stopGeneration(){stopped.set(true);groq.stop()}

    val voicePrefs=remember{context.getSharedPreferences("alex_voice",Context.MODE_PRIVATE)}
    var voiceAuto by remember{mutableStateOf(voicePrefs.getBoolean("auto",true))}
    var listen by remember{mutableStateOf(false)}
    var conversation by remember{mutableStateOf(false)}
    var speechEnded by remember{mutableStateOf(false)}
    var listenRetry by remember{mutableIntStateOf(0)}
    var activeScreen by remember{mutableStateOf(true)}
    var dictate by remember{mutableStateOf(false)}
    var speechEpoch by remember{mutableIntStateOf(0)}
    var playingText by remember{mutableStateOf<String?>(null)}
    var voiceResult by remember{mutableStateOf("")}
    var recognizer by remember{mutableStateOf<SpeechRecognizer?>(null)}
    val neural=remember{NeuralSpeech(context)}
    var selectedVoice by remember{mutableStateOf(NeuralVoice.fromId(voicePrefs.getString("supertonic_voice","m1")))}
    var deleteTarget by remember{mutableStateOf<LocalThread?>(null)}
    var deleteAll by remember{mutableStateOf(false)}
    var pendingDeletes by remember{mutableStateOf(store.pending())}
    var deleteStatus by remember{mutableStateOf("")}
    var showPrivacy by remember{mutableStateOf(false)}
    var showVoices by remember{mutableStateOf(false)}
    val speechRate=1f
    var speechMessage by remember{mutableStateOf("")}
    var speaking by remember{mutableStateOf(false)}
    var voiceBusy by remember{mutableStateOf(false)}
    var voiceJob by remember{mutableStateOf<Job?>(null)}
    var installedVoices by remember{mutableStateOf(NeuralVoice.entries.filter{neural.ready(it)}.toSet())}
    val drawer=rememberDrawerState(DrawerValue.Closed)
    val entries=chats.firstOrNull{it.id==chatId}?.entries.orEmpty()
    val list=rememberLazyListState()
    fun persist(){store.save(chats,pendingDeletes)}
    fun newChat(){nextSuggestions();val id=UUID.randomUUID().toString();chats=listOf(LocalThread(id,"Новый чат",emptyList()))+chats;chatId=id;persist()}
    fun deleteChats(target:LocalThread?){
        if(generating||listen)return
        // Save the tombstone together with local history, before any network call.
        pendingDeletes=if(target==null) pendingDeletes+("*"+UUID.randomUUID().toString()) else pendingDeletes+target.id
        chats=if(target==null)emptyList() else chats.filterNot{it.id==target.id}
        if(target==null||chatId==target.id){chatId="";partial="";input=""}
        persist()
        deleteTarget=null;deleteAll=false
        deleteStatus="Удалено на устройстве. Синхронизация…"
    }
    LaunchedEffect(activeScreen){
        while(activeScreen){
            if(!generating&&pendingDeletes.isNotEmpty()){
                val item=pendingDeletes.firstOrNull{it.startsWith("*")} ?: pendingDeletes.first()
                try{
                    withContext(Dispatchers.IO){groq.deleteChats(if(item.startsWith("*"))null else item)}
                    pendingDeletes=pendingDeletes-item;persist()
                    deleteStatus=if(pendingDeletes.isEmpty())"История удалена с сервера" else "Синхронизация удаления…"
                }catch(e:CancellationException){throw e}
                catch(e:Exception){deleteStatus="Удалено на устройстве. Сервер: "+GroqEngine.describe(e)+". Повторим автоматически.";delay(15000)}
            }else delay(1000)
        }
    }
    fun append(id:String,e:Entry){chats=chats.map{if(it.id==id)it.copy(title=if(it.entries.isEmpty()&&e.role=="user")e.text.take(45)else it.title,entries=it.entries+e)else it};persist()}
    fun stopSpeech(){speechEpoch++;voiceJob?.cancel();voiceJob=null;speaking=false;voiceBusy=false;playingText=null}
    fun chooseVoice(v:NeuralVoice){
        stopSpeech();selectedVoice=v;voicePrefs.edit().putString("supertonic_voice",v.id).remove("fast_voice").apply();speechMessage=""
    }
    fun speak(text:String){
        if(text.isBlank())return
        stopSpeech()
        val chosen=selectedVoice
        val chunks=speechChunks(text)
        if(chunks.isEmpty())return
        voiceBusy=true;speaking=false;playingText=text;speechMessage="Подготовка речи…"
        val epoch=speechEpoch
        voiceJob=scope.launch{
            try{
                neural.speak(chosen,chunks,speechRate){p->scope.launch{if(voiceBusy&&speechEpoch==epoch){speechMessage=p;speaking=p.startsWith("Говорю")}}}
                installedVoices=NeuralVoice.entries.filter{neural.ready(it)}.toSet()
                speechMessage=""
            }catch(e:CancellationException){throw e}
            catch(e:Throwable){if(speechEpoch==epoch)speechMessage=e.message?:"Не удалось озвучить ответ"}
            finally{if(voiceJob==coroutineContext[Job]){voiceBusy=false;speaking=false;playingText=null}}
        }
    }
    fun previewVoice(v:NeuralVoice){
        stopSpeech();voiceBusy=true;speaking=true;speechMessage="Прослушивание: ${v.title}…"
        voiceJob=scope.launch{
            try{if(neural.ready(v))neural.speak(v,listOf("Привет! Я Алекс. Про! Чем могу вам помочь?"),speechRate){}else neural.preview(v);speechMessage=""}
            catch(e:CancellationException){throw e}
            catch(e:Throwable){speechMessage="Не удалось воспроизвести образец"}
            finally{if(voiceJob==coroutineContext[Job]){voiceBusy=false;speaking=false;playingText=null}}
        }
    }
    fun installVoice(){
        stopSpeech()
        val chosen=selectedVoice;voiceBusy=true;speechMessage="Подготовка голоса…"
        val epoch=speechEpoch
        voiceJob=scope.launch{
            try{neural.download(chosen){p->scope.launch{if(voiceBusy&&speechEpoch==epoch)speechMessage=p}};installedVoices=NeuralVoice.entries.filter{neural.ready(it)}.toSet();speechMessage="Голос готов"}
            catch(e:CancellationException){throw e}
            catch(e:Throwable){speechMessage=e.message?:"Не удалось загрузить голос"}
            finally{if(voiceJob==coroutineContext[Job])voiceBusy=false}
        }
    }
    DisposableEffect(Unit){
        onDispose{voiceJob?.cancel();recognizer?.cancel();recognizer?.destroy();if(generating)stopGeneration();CoroutineScope(Dispatchers.IO).launch{neural.close()}}
    }
    fun send(raw:String,aloud:Boolean=false,fromVoice:Boolean=false){
        val q=raw.trim();if(q.isEmpty()||generating)return
        if(pendingDeletes.any{it.startsWith("*")}){status="Ожидается удаление всех чатов с сервера. Попробуйте чуть позже";return}
        if(q.toByteArray(Charsets.UTF_8).size>12000){status="Сообщение слишком большое";return}
        stopSpeech();speechMessage=""
        if(chatId.isEmpty()||chats.none{it.id==chatId})newChat()
        val id=chatId;val speed=mode
        stopped.set(false)
        append(id,Entry("user",q));input="";partial="";generating=true;status="Подключаюсь…"
        val stream=if(aloud)Channel<String>(Channel.UNLIMITED) else null
        val chosen=selectedVoice
        val rate=speechRate
        val epoch=speechEpoch
        if(stream!=null){
            voiceBusy=true;speechMessage="Подготовка речи…"
            voiceJob=scope.launch{
                try{
                    neural.speakStream(chosen,stream,rate){p->scope.launch{if(voiceBusy&&speechEpoch==epoch){speechMessage=p;speaking=p.startsWith("Говорю")}}}
                    installedVoices=NeuralVoice.entries.filter{neural.ready(it)}.toSet()
                    if(speechEpoch==epoch)speechMessage=""
                }catch(e:CancellationException){throw e}
                catch(e:Throwable){if(speechEpoch==epoch){speechMessage=e.message?:"Ошибка озвучивания";conversation=false}}
                finally{stream.cancel();if(voiceJob==coroutineContext[Job]){voiceBusy=false;speaking=false;playingText=null}}
            }
        }
        scope.launch{
            var output="";var failed=false;var emitted=0
            fun flush(final:Boolean){
                if(stream==null)return
                if(emitted>output.length)return
                val rest=output.substring(emitted)
                // Never split a decimal number. Prefer a finished sentence, or a long clause.
                val boundary=if(final)rest.length else Regex("""[!?。]|[.](?=\s|$)""").findAll(rest)
                    .firstOrNull{it.range.last>=6 && it.range.last<rest.length-1}?.range?.last?.plus(1)
                    ?: if(rest.length>=55)rest.lastIndexOf(' ',48).takeIf{it>22}?:0 else 0
                if(boundary>0){
                    emitted+=boundary
                    speechChunks(rest.take(boundary)).forEach{stream.trySend(it)}
                }
            }
            fun publish(text:String){
                if(stopped.get())return
                output=text
                flush(false)
                val snapshot=output;scope.launch{if(generating&&!stopped.get()&&chatId==id)partial=snapshot}
            }
            try{
                withContext(Dispatchers.IO){
                    val buffer=StringBuilder()
                    groq.stream(GroqEngine.requestMode(speed),id,q,if(fromVoice)512 else if(speed=="Быстро")1024 else 2048,fromVoice,{stopped.get()},progress={phase->scope.launch{if(generating&&!stopped.get()&&chatId==id&&partial.isBlank())status=phase}}){delta->
                        buffer.append(delta);publish(buffer.toString())
                    }
                }
                if(!stopped.get()&&output.isBlank())error("Сервис вернул пустой ответ")
            }catch(e:CancellationException){throw e}
            catch(e:Throwable){if(!stopped.get()){failed=true;status=GroqEngine.describe(e)}}
            finally{
                if(!failed&&!stopped.get()){if(stream==null)output=AnswerFormatting.finish(output);flush(true)}
                stream?.close()
                val completed=AnswerFormatting.finish(output)
                if(!failed&&!stopped.get()&&completed.isNotBlank())append(id,Entry("assistant",completed))
                partial="";generating=false
                if(!failed)status=if(stopped.get()||output.isBlank())"Генерация остановлена" else ""
                else conversation=false
            }
        }
    }
    fun stopVoice(){val old=recognizer;recognizer=null;listen=false;speechEnded=false;old?.cancel();old?.destroy()}
    fun startVoice(){
        val intoInput=dictate
        if(generating||listen||voiceBusy||!activeScreen)return
        speechMessage="";voiceResult="";speechEnded=false
        try{
            val onDevice=Build.VERSION.SDK_INT>=31&&SpeechRecognizer.isOnDeviceRecognitionAvailable(context)
            if(!onDevice){conversation=false;status="Распознавание речи недоступно. Установите русский язык в настройках телефона.";return}
            val r=SpeechRecognizer.createOnDeviceSpeechRecognizer(context);recognizer=r;listen=true;status="Слушаю…"
            r.setRecognitionListener(object:RecognitionListener{
                override fun onReadyForSpeech(params:Bundle?){}
                override fun onBeginningOfSpeech(){}
                override fun onRmsChanged(rmsdB:Float){}
                override fun onBufferReceived(buffer:ByteArray?){}
                override fun onEndOfSpeech(){if(recognizer===r){speechEnded=true;status="Распознаю…"}}
                override fun onError(error:Int){if(recognizer===r){
                    stopVoice()
                    if(conversation&&!intoInput&&(error==SpeechRecognizer.ERROR_SPEECH_TIMEOUT||error==SpeechRecognizer.ERROR_NO_MATCH||error==SpeechRecognizer.ERROR_RECOGNIZER_BUSY)){
                        listenRetry++
                        if(error==SpeechRecognizer.ERROR_RECOGNIZER_BUSY&&listenRetry>=4){conversation=false;status="Микрофон занят. Нажмите для продолжения."}else status="Продолжаю слушать…"
                    }else{conversation=false;status="Речь не распознана. Попробуйте снова."}
                }}
                override fun onResults(results:Bundle?){if(recognizer!==r)return;val q=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty();stopVoice();voiceResult=q;if(q.isNotBlank()){listenRetry=0};if(q.isNotBlank()){if(intoInput){input=(input.trimEnd()+if(input.isBlank())q else " "+q).take(1800);status=""}else send(q,voiceAuto,fromVoice=true)}else status="Речь не распознана"}
                override fun onPartialResults(partialResults:Bundle?){if(recognizer!==r)return;voiceResult=partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()}
                override fun onEvent(eventType:Int,params:Bundle?){}
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ru-RU").putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE,true).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true))
        }catch(e:Exception){stopVoice();conversation=false;status="Микрофон недоступен"}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){if(it)startVoice()else{conversation=false;status="Разрешите микрофон"}}
    fun endConversation(){conversation=false;stopVoice();if(generating)stopGeneration();stopSpeech();speechMessage="";status="Разговор остановлен"}
    fun mic(intoInput:Boolean=false){
        if(!intoInput&&conversation){endConversation();return}
        if(listen){if(intoInput&&dictate)recognizer?.stopListening() else stopVoice();return}
        stopSpeech();dictate=intoInput;conversation=!intoInput;listenRetry=0
        if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)startVoice()else permission.launch(Manifest.permission.RECORD_AUDIO)
    }
    // A microphone session ends naturally after silence. Reopen only when the user has left continuous mode running.
    LaunchedEffect(conversation,tab,activeScreen,listen,generating,voiceBusy,listenRetry){
        if(conversation&&tab==1&&activeScreen&&!listen&&!generating&&!voiceBusy){
            delay(if(listenRetry>0)900L else 350L)
            if(conversation&&tab==1&&activeScreen&&!listen&&!generating&&!voiceBusy&&ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED){dictate=false;startVoice()}
        }
    }
    LaunchedEffect(tab){if(tab!=1&&conversation){conversation=false;stopVoice()}}
    val lifecycle=(context as? ComponentActivity)?.lifecycle
    DisposableEffect(lifecycle){
        val observer=LifecycleEventObserver{_,event->
            if(event==Lifecycle.Event.ON_STOP){activeScreen=false;if(conversation&&generating)stopGeneration();conversation=false;stopVoice();stopSpeech()}
            else if(event==Lifecycle.Event.ON_START)activeScreen=true
        }
        lifecycle?.addObserver(observer)
        onDispose{lifecycle?.removeObserver(observer)}
    }
    LaunchedEffect(entries.size,partial){if(tab==0&&(entries.isNotEmpty()||partial.isNotBlank()))runCatching{list.scrollToItem((entries.size-1+if(partial.isNotBlank())1 else 0).coerceAtLeast(0))}}
    MaterialTheme(colorScheme=darkColorScheme(primary=blue,secondary=purple,background=space,surface=surface,onSurface=Color.White)){
        ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=true,drawerContent={
            ModalDrawerSheet(drawerContainerColor=surface){
                Row(Modifier.fillMaxWidth().padding(20.dp),verticalAlignment=Alignment.CenterVertically){Brand();Spacer(Modifier.weight(1f));TextButton(onClick={scope.launch{drawer.close()}}){Text("Закрыть ✕")}}
                Button(onClick={newChat();tab=0;scope.launch{drawer.close()}},enabled=!generating&&!listen,modifier=Modifier.padding(14.dp)){Text("+ Новый чат")}
                LazyColumn(Modifier.weight(1f)){items(chats){c->Row(verticalAlignment=Alignment.CenterVertically){NavigationDrawerItem(label={Text(c.title,maxLines=2)},selected=c.id==chatId,onClick={if(!generating&&!listen){chatId=c.id;tab=0;scope.launch{drawer.close()}}},modifier=Modifier.weight(1f));IconButton(onClick={deleteTarget=c},enabled=!generating&&!listen){Text("✕")}}}}
                if(deleteStatus.isNotBlank())Text(deleteStatus,color=sub,fontSize=12.sp,modifier=Modifier.padding(14.dp))
                TextButton(onClick={tab=2;scope.launch{drawer.close()}}){Text("Настройки")}
            }
        }){
            BackHandler(enabled=drawer.isOpen){scope.launch{drawer.close()}}
            Scaffold(containerColor=space,topBar={
                TopAppBar(title={Brand()},navigationIcon={TextButton(onClick={scope.launch{drawer.open()}}){Text("☰",fontSize=22.sp)}},colors=TopAppBarDefaults.topAppBarColors(containerColor=space))
            },bottomBar={
                Column(Modifier.navigationBarsPadding().imePadding()){
                    if(tab==0){
                        if(entries.isEmpty()&&!generating&&input.isBlank()){
                            Row(Modifier.fillMaxWidth().padding(start=14.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically){
                                Text("Попробуйте спросить",color=sub,fontSize=13.sp,modifier=Modifier.weight(1f))
                                TextButton(onClick={nextSuggestions()}){Text("Другие ↻",fontSize=12.sp)}
                            }
                            LazyRow(contentPadding=PaddingValues(horizontal=12.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)){
                                items(suggestions){q->
                                    OutlinedButton(onClick={send(q)},shape=RoundedCornerShape(14.dp),modifier=Modifier.widthIn(max=230.dp),enabled=!listen){Text(q,maxLines=2,fontSize=13.sp)}
                                }
                            }
                        }
                        Row(Modifier.padding(horizontal=12.dp,vertical=5.dp),verticalAlignment=Alignment.CenterVertically){
                            OutlinedTextField(input,{input=it.take(1800)},modifier=Modifier.weight(1f),placeholder={Text("Спроси ALEX PRO…")},maxLines=4,enabled=!generating,shape=RoundedCornerShape(24.dp),trailingIcon={IconButton(onClick={mic(true)},enabled=!generating&&(!listen||dictate)){Text(if(listen&&dictate)"■" else "🎙",fontSize=21.sp)}})
                            Spacer(Modifier.width(8.dp))
                            FilledIconButton(onClick={if(generating){stopGeneration();stopSpeech()}else send(input)},enabled=generating||(!listen&&input.isNotBlank())){Text(if(generating)"■" else "➤",fontSize=19.sp)}
                        }
                    }
                    NavigationBar(containerColor=Color(0xFF090D1C)){
                        listOf("▤" to "Чат","◉" to "Голос","⚙" to "Настройки").forEachIndexed{i,p->NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Text(p.first,fontSize=24.sp)},label={Text(p.second)})}
                    }
                }
            }){pad->
                Column(Modifier.fillMaxSize().padding(pad).background(Brush.verticalGradient(listOf(space,Color(0xFF0B1028),space)))){
                    if(tab==1){
                        Column(Modifier.fillMaxSize().padding(horizontal=20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Spacer(Modifier.weight(.35f))
                            Orb(generating||listen||speaking,Modifier.fillMaxWidth().weight(2.3f))
                            Text(if(listen)if(speechEnded)"Распознаю…" else "Слушаю…" else if(speaking)"Говорю…" else if(generating)"Думаю…" else if(voiceBusy)"Подготовка голоса…" else "Готов к разговору",fontSize=23.sp,fontWeight=FontWeight.SemiBold)
                            Text(if(listen||generating&&!speaking)status else if(speechMessage.isNotBlank())speechMessage else if(voiceResult.isNotBlank())voiceResult else status,color=sub,textAlign=TextAlign.Center,modifier=Modifier.padding(8.dp))
                            if(partial.isNotBlank())Text(partial.takeLast(250),maxLines=4,color=Color.White,textAlign=TextAlign.Center)
                            Wave(generating||listen||speaking)
                            if(conversation)Text("Разговор включён · микрофон возобновится после ответа",color=sub,fontSize=12.sp,textAlign=TextAlign.Center)
                            Row(Modifier.fillMaxWidth().padding(vertical=12.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically){
                                FilledTonalIconButton(onClick={tab=0},modifier=Modifier.size(48.dp)){Text("⌨",fontSize=22.sp)}
                                Button(onClick={if(conversation)endConversation()else if(generating){stopGeneration();stopSpeech()}else mic()},modifier=Modifier.size(76.dp),shape=CircleShape,colors=ButtonDefaults.buttonColors(containerColor=purple,contentColor=Color.White),contentPadding=PaddingValues(0.dp)){Text(if(conversation||generating||listen)"■" else "🎙",fontSize=27.sp)}
                                FilledTonalIconButton(onClick={tab=2},modifier=Modifier.size(48.dp)){Text("⚙",fontSize=22.sp)}
                            }
                            if(voiceBusy)TextButton(onClick={conversation=false;stopSpeech();speechMessage="Остановлено"}){Text("Остановить озвучивание")} else if(entries.any{it.role=="assistant"} && !generating)TextButton(onClick={speak(entries.last{it.role=="assistant"}.text)}){Text("Озвучить последний ответ")}
                            Spacer(Modifier.weight(.25f))
                        }
                    }else if(tab==0){
                        LazyColumn(state=list,modifier=Modifier.weight(1f).fillMaxWidth(),contentPadding=PaddingValues(14.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            if(entries.isEmpty()&&partial.isBlank())item{Column(Modifier.fillMaxWidth().padding(top=28.dp),horizontalAlignment=Alignment.CenterHorizontally){Orb(false,Modifier.width(180.dp).height(160.dp));Text("Чем могу помочь?",fontSize=24.sp,fontWeight=FontWeight.Bold)}}
                            items(entries){m->Bubble(m,onSpeak={if(playingText==m.text&&voiceBusy){stopSpeech();speechMessage="Остановлено"}else speak(m.text)},active=playingText==m.text&&voiceBusy,actionsEnabled=!listen&&!generating)}
                            if(partial.isNotBlank())item{Bubble(Entry("assistant",partial),isPartial=true)}
                            if(generating)item{Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp);Text("Генерация…",color=sub)}}
                        }
                        Row(Modifier.padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){Text(if(listen&&dictate)status else if(speechMessage.isNotBlank())speechMessage else status,color=sub,fontSize=12.sp,modifier=Modifier.weight(1f))}
                        Row(Modifier.padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("Авто","Быстро","Умно").forEach{m->FilterChip(selected=m==mode,onClick={chooseMode(m)},label={Text(m)},enabled=!generating)}}
                    }else{
                        LazyColumn(contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            item{Text("Настройки",fontSize=25.sp,fontWeight=FontWeight.Bold)}
                            item{Row(verticalAlignment=Alignment.CenterVertically){Text("Озвучивать голосовые ответы",Modifier.weight(1f));Switch(voiceAuto,{voiceAuto=it;voicePrefs.edit().putBoolean("auto",it).apply()})}}
                            item{
                                Text("Озвучивание всегда использует выбранный голос ALEX PRO.",color=sub,fontSize=12.sp)
                                Text("Голос ALEX PRO",fontWeight=FontWeight.SemiBold)
                                OutlinedButton(onClick={showVoices=true},modifier=Modifier.fillMaxWidth(),enabled=!listen&&!generating&&!voiceBusy){Text(selectedVoice.title+"  ▾")}
                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    if(voiceBusy)TextButton(onClick={conversation=false;stopSpeech();speechMessage="Остановлено"}){Text("Остановить")}
                                    else{
                                        if(selectedVoice !in installedVoices)TextButton(onClick={installVoice()},enabled=!listen&&!generating){Text("Подготовить голос")}
                                        TextButton(onClick={previewVoice(selectedVoice)},enabled=!listen&&!generating){Text("Прослушать")}
                                    }
                                }
                                if(speechMessage.isNotBlank())Text(speechMessage,color=sub,fontSize=13.sp)
                            }
                            item{
                                Text("Обновления",fontWeight=FontWeight.SemiBold)
                                Row(verticalAlignment=Alignment.CenterVertically){Text("Автоматически скачивать",Modifier.weight(1f));Switch(autoUpdate,{autoUpdate=it;updatePrefs.edit().putBoolean("auto",it).apply();if(it)checkUpdates()})}
                                if(updateBusy&&updateProgress>=0){LinearProgressIndicator(progress={updateProgress/100f},modifier=Modifier.fillMaxWidth());Text("$updateProgress%")}
                                if(updateText.isNotBlank())Text(updateText,color=sub,fontSize=13.sp)
                                if(updateFile!=null)Button(onClick={installUpdate()},enabled=!updateBusy){Text("Установить обновление")}
                                else OutlinedButton(onClick={checkUpdates(true)},enabled=!updateBusy){Text("Проверить обновления")}
                            }
                            item{
                                Text("Память",fontWeight=FontWeight.SemiBold)
                                Text("Запоминает отдельные факты между чатами.",color=sub,fontSize=13.sp)
                                OutlinedButton(enabled=!memoryBusy&&!generating&&!listen,onClick={scope.launch{memoryBusy=true;memoryStatus="";try{val data=withContext(Dispatchers.IO){groq.getMemory()};memoryText=data.optString("memory");memoryEnabled=data.optBoolean("enabled",true);memoryOpen=true}catch(e:Exception){memoryStatus=GroqEngine.describe(e)}finally{memoryBusy=false}}}){Text("Управление памятью")}
                                if(memoryStatus.isNotBlank())Text(memoryStatus,color=sub)
                            }
                            item{if(deleteStatus.isNotBlank())Text(deleteStatus,color=sub,fontSize=12.sp);TextButton(onClick={deleteAll=true},enabled=chats.isNotEmpty()&&!generating&&!listen){Text("Удалить все чаты")}}
                            item{Text("О приложении",fontWeight=FontWeight.SemiBold);Text("ALEX PRO $appVersion",color=sub);TextButton(onClick={context.startActivity(Intent(Intent.ACTION_VIEW,android.net.Uri.parse("https://t.me/the_real_aleksandrovich")))}){Text("Создатель: Юрий · AlexProApps")};TextButton(onClick={showPrivacy=true}){Text("Конфиденциальность")}}
                        }
                    }
                }
            }
        }
        if(memoryOpen)AlertDialog(onDismissRequest={if(!memoryBusy)memoryOpen=false},title={Text("Долговременная память")},text={Column{
            Row(verticalAlignment=Alignment.CenterVertically){Text("Включить память",Modifier.weight(1f));Switch(memoryEnabled,{memoryEnabled=it},enabled=!memoryBusy)}
            Text("Отключение удалит сохранённые заметки. История чатов останется.",fontSize=12.sp,color=sub)
            OutlinedTextField(value=memoryText,onValueChange={if(it.toByteArray(Charsets.UTF_8).size<=3900)memoryText=it},enabled=memoryEnabled&&!memoryBusy,minLines=3,maxLines=6,label={Text("Сохранённые факты")})
            TextButton(enabled=!memoryBusy,onClick={memoryText=""}){Text("Очистить память")}
            if(memoryStatus.isNotBlank())Text(memoryStatus,color=sub)
        }},confirmButton={TextButton(enabled=!memoryBusy,onClick={scope.launch{memoryBusy=true;try{withContext(Dispatchers.IO){groq.saveMemory(memoryText,memoryEnabled)};memoryOpen=false;memoryStatus="Память сохранена"}catch(e:Exception){memoryStatus=GroqEngine.describe(e)}finally{memoryBusy=false}}}){Text("Сохранить")}},dismissButton={TextButton(enabled=!memoryBusy,onClick={memoryOpen=false}){Text("Отмена")}})
        if(updateDialog)AlertDialog(onDismissRequest={updateDialog=false},title={Text(if(updateFile!=null)"Доступно обновление" else "Обновления")},text={Text(if(updateFile!=null)"ALEX PRO "+availableUpdate?.version+"\n"+updateText else updateText)},confirmButton={TextButton(onClick={if(updateFile!=null)installUpdate() else updateDialog=false}){Text(if(updateFile!=null)"Установить" else "OK")}},dismissButton={if(updateFile!=null)TextButton(onClick={updateDialog=false}){Text("Позже")}})
        if(deleteTarget!=null||deleteAll)AlertDialog(onDismissRequest={deleteTarget=null;deleteAll=false},title={Text(if(deleteAll)"Удалить все чаты?" else "Удалить чат?")},text={Text("История сразу исчезнет с устройства. Если сервер недоступен, удаление будет повторено автоматически.")},confirmButton={TextButton(onClick={deleteChats(if(deleteAll)null else deleteTarget)},colors=ButtonDefaults.textButtonColors(contentColor=Color(0xFFFF7777))){Text("Удалить")}},dismissButton={TextButton(onClick={deleteTarget=null;deleteAll=false},colors=ButtonDefaults.textButtonColors(contentColor=blue)){Text("Отмена")}})

        if(showPrivacy)AlertDialog(onDismissRequest={showPrivacy=false},title={Text("Конфиденциальность")},text={
            Text("Для ответа требуется интернет. Сообщения и контекст передаются облачному серверу Supabase и поставщику языковых моделей Groq. Сервер использует анонимную учётную запись и сохраняет контекст диалогов; история и настройки также сохраняются на устройстве. Не отправляйте пароли и другие чувствительные данные. Распознавание речи и озвучивание выполняются на устройстве; для подготовки голоса могут скачиваться файлы. Ключ доступа к языковым моделям хранится только на сервере.")
        },confirmButton={TextButton(onClick={showPrivacy=false}){Text("Закрыть")}})
        if(showVoices)AlertDialog(onDismissRequest={stopSpeech();showVoices=false},title={Text("Выбор голоса")},text={
            LazyColumn(Modifier.heightIn(max=420.dp)){
                item{Text("Можно прослушать образец перед выбором голоса.",color=sub,fontSize=12.sp,modifier=Modifier.padding(bottom=8.dp))}
                items(NeuralVoice.entries.toList()){v->
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically){
                        RadioButton(selected=v==selectedVoice,onClick={chooseVoice(v)})
                        Text(v.title,modifier=Modifier.weight(1f),fontSize=14.sp)
                        TextButton(onClick={chooseVoice(v);previewVoice(v)}){Text("▶",fontSize=18.sp)}
                    }
                }
            }
        },confirmButton={TextButton(onClick={stopSpeech();showVoices=false}){Text("Готово")}})

    }
}
@Composable private fun Bubble(m:Entry,onSpeak:(()->Unit)?=null,active:Boolean=false,actionsEnabled:Boolean=true,isPartial:Boolean=false){
    val context=LocalContext.current
    val own=m.role=="user"
    Column(Modifier.fillMaxWidth(),horizontalAlignment=if(own)Alignment.End else Alignment.Start){
        Surface(shape=RoundedCornerShape(18.dp),color=if(own)Color(0xFF192F56) else surface,modifier=Modifier.fillMaxWidth(if(own).85f else .97f).border(1.dp,if(own)blue.copy(alpha=.25f)else purple.copy(alpha=.13f),RoundedCornerShape(18.dp))){
            Column(Modifier.padding(14.dp)){Text(if(own)"Вы" else "ALEX PRO",color=if(own)sub else blue,fontSize=12.sp,fontWeight=FontWeight.Medium);Spacer(Modifier.height(6.dp));SelectionContainer{if(own)Text(m.text,color=Color.White,fontSize=16.sp,lineHeight=24.sp) else MarkdownAnswer(if(isPartial)m.text else AnswerFormatting.finish(m.text))}
                if(!own&&onSpeak!=null){
                    Spacer(Modifier.height(6.dp))
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                        TextButton(onClick={
                            (context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("ALEX PRO",AnswerFormatting.plain(AnswerFormatting.finish(m.text))))
                            if(Build.VERSION.SDK_INT<33)Toast.makeText(context,"Ответ скопирован",Toast.LENGTH_SHORT).show()
                        },contentPadding=PaddingValues(horizontal=4.dp)){Text("Копировать",fontSize=12.sp)}
                        TextButton(onClick={
                            val intent=Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT,AnswerFormatting.plain(AnswerFormatting.finish(m.text)))
                            context.startActivity(Intent.createChooser(intent,"Поделиться ответом"))
                        },contentPadding=PaddingValues(horizontal=4.dp)){Text("Поделиться",fontSize=12.sp)}
                        TextButton(onClick=onSpeak,enabled=actionsEnabled,contentPadding=PaddingValues(horizontal=4.dp)){Text(if(active)"Стоп" else "Слушать",fontSize=12.sp)}
                    }
                }
            }
        }
    }
}

private fun formattedAnswer(raw:String)=buildAnnotatedString{
    val text=raw
    val markup=Regex("""\[([^\]\n]+)\]\s*\((https?://[^\s)]+)\)|(https?://[^\s<>\[\]\)]+)|\*\*(.+?)\*\*|__(.+?)__""")
    var pos=0
    for(match in markup.findAll(text)){
        append(AnswerFormatting.plain(text.substring(pos,match.range.first),trim=false))
        val url=match.groupValues[2].ifBlank{match.groupValues[3].trimEnd('.', ',', ';', '!')}
        if(url.isNotBlank()){
            val label=match.groupValues[1].ifBlank{runCatching{android.net.Uri.parse(url).host}.getOrNull() ?: url}
            withLink(LinkAnnotation.Url(url, TextLinkStyles(style=SpanStyle(color=blue,textDecoration=TextDecoration.Underline)))){append(label)}
            if(match.groupValues[3].isNotBlank())append(match.groupValues[3].removePrefix(url))
        }else withStyle(SpanStyle(fontWeight=FontWeight.Bold)){append(AnswerFormatting.plain(match.groupValues[4].ifBlank{match.groupValues[5]}))}
        pos=match.range.last+1
    }
    val tail=text.substring(pos)
    append(AnswerFormatting.plain(tail,trim=false))
}


@Composable private fun MarkdownAnswer(raw:String){
    Column(verticalArrangement=Arrangement.spacedBy(4.dp)){
        for(block in AnswerFormatting.blocks(raw)){
            when(block.kind){
                "table" -> Column(Modifier.horizontalScroll(rememberScrollState()).border(1.dp,sub.copy(alpha=.35f))){
                    block.lines.forEachIndexed { index,line ->
                        Row(Modifier.background(if(index==0)blue.copy(alpha=.12f) else Color.Transparent)){
                            AnswerFormatting.cells(line).forEach { cell ->
                                Text(formattedAnswer(cell),Modifier.width(180.dp).border(.5.dp,sub.copy(alpha=.25f)).padding(8.dp),color=Color.White,fontSize=14.sp,fontWeight=if(index==0)FontWeight.Bold else FontWeight.Normal)
                            }
                        }
                    }
                }
                "code" -> Text(block.lines.joinToString("\n"),Modifier.fillMaxWidth().background(Color(0xFF080B14),RoundedCornerShape(8.dp)).padding(10.dp).horizontalScroll(rememberScrollState()),color=Color.White,fontFamily=androidx.compose.ui.text.font.FontFamily.Monospace,fontSize=13.sp)
                "rule" -> HorizontalDivider(color=sub.copy(alpha=.35f))
                "heading" -> Text(formattedAnswer(block.lines.first()),color=blue,fontSize=19.sp,fontWeight=FontWeight.Bold)
                else -> Text(formattedAnswer(block.lines.joinToString("\n")),color=Color.White,fontSize=16.sp,lineHeight=24.sp)
            }
        }
    }
}

