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
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.core.*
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
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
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
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{LocalAlex()}}
}
private class History(context:Context){
    private val prefs=context.getSharedPreferences("alex_offline_history",Context.MODE_PRIVATE)
    fun read():List<LocalThread> = runCatching{
        val arr=JSONArray(prefs.getString("chats","[]"));(0 until arr.length()).map{ i ->
            val t=arr.getJSONObject(i);val e=t.getJSONArray("entries")
            LocalThread(t.getString("id"),t.getString("title"),(0 until e.length()).map{j->val m=e.getJSONObject(j);Entry(m.getString("role"),m.getString("text"))})
        }
    }.getOrDefault(emptyList())
    fun save(all:List<LocalThread>){val a=JSONArray();all.forEach{t->val es=JSONArray();t.entries.forEach{es.put(JSONObject().put("role",it.role).put("text",it.text))};a.put(JSONObject().put("id",t.id).put("title",t.title).put("entries",es))};prefs.edit().putString("chats",a.toString()).apply()}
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
@Composable private fun LocalAlex(){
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
    val appVersion=remember{context.packageManager.getPackageInfo(context.packageName,0).versionName ?: "2.5.0"}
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
    val download=remember{ModelDownload(context)}
    val store=remember{History(context)}
    var chats by remember{mutableStateOf(store.read())}
    var chatId by remember{mutableStateOf("")}
    var tab by remember{mutableIntStateOf(0)}
    var suggestions by remember{mutableStateOf(promptIdeas.shuffled().take(4))}
    var ready by remember{mutableStateOf(download.ready)}
    var downloading by remember{mutableStateOf(false)}
    var pct by remember{mutableIntStateOf(0)}
    var status by remember{mutableStateOf(if(ready)"" else "Подготовка приложения…")}
    var generating by remember{mutableStateOf(false)}
    var loadingJob by remember{mutableStateOf<Job?>(null)}
    var partial by remember{mutableStateOf("")}
    var input by remember{mutableStateOf("")}
    val cloudPrefs=remember{context.getSharedPreferences("alex_cloud",Context.MODE_PRIVATE)}
    val keyStore=remember{GroqKeyStore(context)}
    val groq=remember{GroqEngine()}
    var hasKey by remember{mutableStateOf(keyStore.read()!=null)}
    var keyInput by remember{mutableStateOf("")}
    var connection by remember{mutableStateOf("")}
    var checking by remember{mutableStateOf(false)}
    var provider by remember{mutableStateOf(cloudPrefs.getString("provider","Авто") ?: "Авто")}
    var selectedModel by remember{mutableStateOf(cloudPrefs.getString("model","") ?: "")}
    var models by remember{mutableStateOf(emptyList<String>())}
    var showModels by remember{mutableStateOf(false)}
    var mode by remember{mutableStateOf(cloudPrefs.getString("speed","Авто") ?: "Авто")}
    val stopped=remember{AtomicBoolean(false)}
    val canAnswer=when(provider){"Groq"->hasKey;"Локально"->ready;else->ready||hasKey}
    fun chooseProvider(value:String){provider=value;cloudPrefs.edit().putString("provider",value).apply()}
    fun chooseMode(value:String){mode=value;cloudPrefs.edit().putString("speed",value).apply()}
    fun checkCloud(){
        if(checking || generating)return
        val key=keyStore.read() ?: run{connection="Сначала сохраните API-ключ";return}
        checking=true;connection="Проверяю Groq…"
        scope.launch{
            try{
                models=withContext(Dispatchers.IO){groq.models(key)}
                if(selectedModel.isNotBlank()&&selectedModel !in models){selectedModel="";cloudPrefs.edit().remove("model").apply()}
                connection="Подключено · моделей: ${models.size}"
            }catch(e:CancellationException){throw e}
            catch(e:Exception){connection=if(e is java.io.IOException)"Нет соединения с Groq" else e.message ?: "Ошибка Groq"}
            finally{checking=false}
        }
    }
    fun stopGeneration(){stopped.set(true);groq.stop();runCatching{OfflineEngine.nativeStop()}}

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
    var showVoices by remember{mutableStateOf(false)}
    var speechRate by remember{mutableFloatStateOf(voicePrefs.getFloat("neural_rate",1f).coerceIn(.75f,1.15f))}
    var speechMessage by remember{mutableStateOf("")}
    var speaking by remember{mutableStateOf(false)}
    var voiceBusy by remember{mutableStateOf(false)}
    var voiceJob by remember{mutableStateOf<Job?>(null)}
    var installedVoices by remember{mutableStateOf(NeuralVoice.entries.filter{neural.ready(it)}.toSet())}
    val drawer=rememberDrawerState(DrawerValue.Closed)
    val entries=chats.firstOrNull{it.id==chatId}?.entries.orEmpty()
    val list=rememberLazyListState()
    fun persist(){store.save(chats)}
    fun newChat(){suggestions=promptIdeas.shuffled().take(4);val id=UUID.randomUUID().toString();chats=listOf(LocalThread(id,"Новый чат",emptyList()))+chats;chatId=id;persist()}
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
        val chosen=selectedVoice;voiceBusy=true;speechMessage="Загрузка речевого движка…"
        val epoch=speechEpoch
        voiceJob=scope.launch{
            try{neural.download(chosen){p->scope.launch{if(voiceBusy&&speechEpoch==epoch)speechMessage=p}};installedVoices=NeuralVoice.entries.filter{neural.ready(it)}.toSet();speechMessage="Голос готов"}
            catch(e:CancellationException){throw e}
            catch(e:Throwable){speechMessage=e.message?:"Не удалось загрузить голос"}
            finally{if(voiceJob==coroutineContext[Job])voiceBusy=false}
        }
    }
    DisposableEffect(Unit){
        onDispose{voiceJob?.cancel();recognizer?.cancel();recognizer?.destroy();if(generating)stopGeneration();download.cancel();CoroutineScope(Dispatchers.IO).launch{neural.close()}}
    }
    fun startDownload(){if(downloading||ready)return;downloading=true;pct=0;status="Загрузка файлов…";loadingJob=scope.launch{
        try{download.download{p,s->scope.launch{pct=p;status=s}};ready=download.ready;status=""}
        catch(e:CancellationException){status="Загрузка приостановлена"}
        catch(e:Exception){status=e.message?:"Ошибка загрузки"}
        finally{downloading=false}
    }}
    LaunchedEffect(provider){if(provider=="Локально"&&!ready)startDownload()}
    LaunchedEffect(ready){if(ready)withContext(Dispatchers.IO){runCatching{OfflineEngine.nativeWarm(download.model.absolutePath)}}}
    fun send(raw:String,aloud:Boolean=false,fromVoice:Boolean=false){
        val q=raw.trim();if(q.isEmpty()||generating||checking)return
        if(!canAnswer){status="Добавьте ключ Groq в настройках или скачайте локальную модель";return}
        if(provider=="Groq"&&!hasKey){status="Добавьте ключ Groq в настройках";return}
        stopSpeech();speechMessage=""
        if(chatId.isEmpty()||chats.none{it.id==chatId})newChat()
        val id=chatId;val history=chats.first{it.id==id}.entries
        val old=history.takeLast(if(fromVoice)2 else if(mode=="Умно")8 else 4)
        val route=provider;val requestedModel=selectedModel;val speed=mode
        val key=if(route!="Локально")keyStore.read()else null
        val localReady=ready
        stopped.set(false)
        append(id,Entry("user",q));input="";partial="";generating=true;status=if(key!=null)"Groq · думаю…" else "Локальная модель · думаю…"
        val prompt=buildString{
            append("<|im_start|>system\nТы ALEX PRO. Отвечай по-русски, точно и без повторов. "+(if(fromVoice)"Ответь сразу, максимум 2 коротких предложения, без списков. " else "Не добавляй лишние пункты. Заканчивай ответ полной фразой. ")+"<|im_end|>\n")
            old.forEach{append("<|im_start|>"+it.role+"\n"+it.text.take(if(fromVoice)120 else 400).replace("<|","‹|")+"<|im_end|>\n")}
            append("<|im_start|>user\n"+q.take(1800).replace("<|","‹|")+"<|im_end|>\n<|im_start|>assistant\n")
        }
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
                var cloudDone=false
                if(key!=null && route!="Локально"){
                    try{
                        val available=models.ifEmpty { withContext(Dispatchers.IO){groq.models(key)} }
                        models=available
                        if(stopped.get())return@launch
                        val chosenModel=GroqEngine.choose(available,requestedModel,fromVoice||speed=="Быстро")
                        status="Groq · $chosenModel"
                        val messages=JSONArray().put(JSONObject().put("role","system").put("content",
                            "Ты ALEX PRO, полезный ассистент. Отвечай на русском языке, точно и без выдумок. Если не уверен, скажи об этом. "+if(fromVoice)"Ответь кратко, естественно для устного разговора." else "Используй понятное оформление и отвечай по существу."))
                        history.takeLast(24).forEach{messages.put(JSONObject().put("role",it.role).put("content",it.text.take(3000)))}
                        messages.put(JSONObject().put("role","user").put("content",q))
                        withContext(Dispatchers.IO){
                            val buffer=StringBuilder()
                            groq.stream(key,chosenModel,messages,if(fromVoice)256 else if(speed=="Быстро")1024 else 2048,{stopped.get()}){delta->
                                buffer.append(delta);publish(buffer.toString())
                            }
                        }
                        if(!stopped.get()&&output.isBlank())error("Groq вернул пустой ответ")
                        cloudDone=true
                    }catch(e:CancellationException){throw e}
                    catch(e:Exception){
                        if(stopped.get())cloudDone=true
                        else if(route=="Авто"&&localReady&&output.isBlank()){models=emptyList();status="Groq недоступен · локальная модель"}
                        else {models=emptyList();throw e}
                    }
                }
                if(!cloudDone&&!stopped.get()){
                    check(localReady){"Локальная модель не загружена. Откройте настройки."}
                    withContext(Dispatchers.IO){
                        OfflineEngine.nativeGenerate(download.model.absolutePath,prompt.toByteArray(Charsets.UTF_8),if(fromVoice)if(speed=="Умно")96 else 64 else when(speed){"Быстро"->96;"Умно"->512;else->256},Runtime.getRuntime().availableProcessors().coerceIn(2,if(aloud)3 else 4),object:OfflineEngine.Output{
                            override fun onText(bytes:ByteArray){publish(bytes.toString(Charsets.UTF_8).trimEnd('\uFFFD'))}
                        })
                    }
                }
            }catch(e:CancellationException){throw e}
            catch(e:Throwable){if(!stopped.get()){failed=true;status=if(e is java.io.IOException)"Нет соединения с Groq" else e.message ?: "Не удалось подготовить ответ"}}
            finally{
                if(!failed&&!stopped.get()){if(stream==null)output=AnswerFormatting.finish(output);flush(true)}
                stream?.close()
                val completed=AnswerFormatting.finish(output)
                if(completed.isNotBlank())append(id,Entry("assistant",completed))
                partial="";generating=false
                if(!failed)status=if(stopped.get()||output.isBlank())"Генерация остановлена" else ""
                else conversation=false
            }
        }
    }
    fun stopVoice(){val old=recognizer;recognizer=null;listen=false;speechEnded=false;old?.cancel();old?.destroy()}
    fun startVoice(){
        val intoInput=dictate
        if((!canAnswer&&!dictate)||generating||listen||voiceBusy||!activeScreen)return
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
        ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=!generating&&!listen,drawerContent={
            ModalDrawerSheet(drawerContainerColor=surface){
                Row(Modifier.padding(20.dp)){Brand()}
                Button(onClick={newChat();tab=0;scope.launch{drawer.close()}},enabled=!generating&&!listen,modifier=Modifier.padding(14.dp)){Text("+ Новый чат")}
                LazyColumn(Modifier.weight(1f)){items(chats){c->NavigationDrawerItem(label={Text(c.title,maxLines=2)},selected=c.id==chatId,onClick={if(!generating&&!listen){chatId=c.id;tab=0;scope.launch{drawer.close()}}})}}
                TextButton(onClick={tab=2;scope.launch{drawer.close()}}){Text("Настройки")}
            }
        }){
            Scaffold(containerColor=space,topBar={
                TopAppBar(title={Brand()},navigationIcon={TextButton(onClick={scope.launch{drawer.open()}}){Text("☰",fontSize=22.sp)}},colors=TopAppBarDefaults.topAppBarColors(containerColor=space))
            },bottomBar={
                Column(Modifier.navigationBarsPadding().imePadding()){
                    if(tab==0){
                        if(entries.isEmpty()&&!generating&&input.isBlank()){
                            Row(Modifier.fillMaxWidth().padding(start=14.dp,end=8.dp),verticalAlignment=Alignment.CenterVertically){
                                Text("Попробуйте спросить",color=sub,fontSize=13.sp,modifier=Modifier.weight(1f))
                                TextButton(onClick={suggestions=promptIdeas.filterNot{it in suggestions}.shuffled().take(4)}){Text("Другие ↻",fontSize=12.sp)}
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
                            FilledIconButton(onClick={if(generating){stopGeneration();stopSpeech()}else send(input)},enabled=generating||(canAnswer&&!checking&&!listen&&input.isNotBlank())){Text(if(generating)"■" else "➤",fontSize=19.sp)}
                        }
                    }
                    NavigationBar(containerColor=Color(0xFF090D1C)){
                        listOf("▤" to "Чат","◉" to "Голос","⚙" to "Настройки").forEachIndexed{i,p->NavigationBarItem(selected=tab==i,onClick={tab=i},icon={Text(p.first,fontSize=24.sp)},label={Text(p.second)})}
                    }
                }
            }){pad->
                Column(Modifier.fillMaxSize().padding(pad).background(Brush.verticalGradient(listOf(space,Color(0xFF0B1028),space)))){
                    if(!ready&&provider=="Локально"&&tab!=2){
                        Column(Modifier.fillMaxWidth().padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally){
                            Orb(downloading,Modifier.fillMaxWidth().height(220.dp))
                            Text("ALEX PRO OFFLINE",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
                            Spacer(Modifier.height(18.dp))
                            if(downloading){
                                Text("Первый запуск",fontWeight=FontWeight.SemiBold)
                                Spacer(Modifier.height(12.dp))
                                LinearProgressIndicator(progress={pct/100f},modifier=Modifier.fillMaxWidth())
                                Text("$pct% · $status",color=sub,modifier=Modifier.padding(top=10.dp))
                                Text("Однократная загрузка около 491 МБ",color=sub,textAlign=TextAlign.Center)
                                OutlinedButton(onClick={download.cancel();loadingJob?.cancel()}){Text("Приостановить")}
                            }else{
                                Text(status,color=sub,textAlign=TextAlign.Center,modifier=Modifier.padding(top=8.dp))
                                Button(onClick={startDownload()},modifier=Modifier.fillMaxWidth()){Text("Продолжить загрузку")}
                            }
                        }
                    }else if(tab==1){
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
                            if(entries.isEmpty()&&partial.isBlank())item{Column(Modifier.fillMaxWidth().padding(top=28.dp),horizontalAlignment=Alignment.CenterHorizontally){Orb(false,Modifier.width(180.dp).height(160.dp));Text("Чем могу помочь?",fontSize=24.sp,fontWeight=FontWeight.Bold);if(!canAnswer)TextButton(onClick={tab=2}){Text("Подключить Groq или скачать модель")}}}
                            items(entries){m->Bubble(m,onSpeak={if(playingText==m.text&&voiceBusy){stopSpeech();speechMessage="Остановлено"}else speak(m.text)},active=playingText==m.text&&voiceBusy,actionsEnabled=!listen&&!generating)}
                            if(partial.isNotBlank())item{Bubble(Entry("assistant",partial),isPartial=true)}
                            if(generating)item{Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){CircularProgressIndicator(Modifier.size(18.dp),strokeWidth=2.dp);Text("Генерация…",color=sub)}}
                        }
                        Row(Modifier.padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically){Text(if(listen&&dictate)status else if(speechMessage.isNotBlank())speechMessage else status,color=sub,fontSize=12.sp,modifier=Modifier.weight(1f));TextButton(onClick={tab=1}){Text("Голос")}}
                        Row(Modifier.padding(horizontal=10.dp),horizontalArrangement=Arrangement.spacedBy(5.dp)){listOf("Авто","Быстро","Умно").forEach{m->FilterChip(selected=m==mode,onClick={chooseMode(m)},label={Text(m)},enabled=!generating)}}
                    }else{
                        LazyColumn(contentPadding=PaddingValues(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                            item{Text("Настройки",fontSize=25.sp,fontWeight=FontWeight.Bold)}
                            item{
                                Text("Движок нейросети",fontWeight=FontWeight.SemiBold)
                                Row(horizontalArrangement=Arrangement.spacedBy(5.dp)){
                                    listOf("Авто","Groq","Локально").forEach{v->FilterChip(provider==v,{chooseProvider(v)},{Text(v)},enabled=!generating&&!checking)}
                                }
                                Text("Авто использует Groq с вашим ключом, при сбое — скачанную локальную модель. Groq передаёт вопрос и недавний контекст на сервер.",color=sub,fontSize=12.sp)
                                Text(if(hasKey)"API-ключ зашифрован и сохранён на телефоне" else "API-ключ Groq не добавлен",color=sub)
                                OutlinedTextField(keyInput,{keyInput=it.take(256)},label={Text("API-ключ Groq")},placeholder={Text("gsk_…")},singleLine=true,visualTransformation=PasswordVisualTransformation(),keyboardOptions=KeyboardOptions(keyboardType=KeyboardType.Password),modifier=Modifier.fillMaxWidth(),enabled=!generating&&!checking)
                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    Button(onClick={
                                        try{keyStore.save(keyInput.trim());keyInput="";hasKey=true;models=emptyList();chooseProvider("Авто");checkCloud()}
                                        catch(e:Exception){connection="Не удалось сохранить ключ. Проверьте формат gsk_…"}
                                    },enabled=keyInput.isNotBlank()&&!generating&&!checking){Text("Сохранить")}
                                    OutlinedButton(onClick={checkCloud()},enabled=hasKey&&!checking&&!generating){Text("Проверить")}
                                }
                                if(hasKey)TextButton(onClick={keyStore.clear();hasKey=false;models=emptyList();connection="Ключ удалён";keyInput=""},enabled=!generating&&!checking){Text("Удалить ключ")}
                                if(checking)LinearProgressIndicator(Modifier.fillMaxWidth())
                                if(connection.isNotBlank())Text(connection,color=sub,fontSize=13.sp)
                                OutlinedButton(onClick={showModels=true},enabled=models.isNotEmpty()&&!checking&&!generating,modifier=Modifier.fillMaxWidth()){Text(if(selectedModel.isBlank())"Модель: автоматически" else selectedModel)}
                                if(models.isEmpty()&&hasKey)Text("Нажмите «Проверить» для загрузки списка моделей.",color=sub,fontSize=12.sp)
                                Text("Автономная модель",fontWeight=FontWeight.SemiBold)
                                if(ready)Text("Скачана · готова к работе",color=sub)
                                else if(downloading){LinearProgressIndicator(progress={pct/100f},modifier=Modifier.fillMaxWidth());Text("$pct% · $status");TextButton(onClick={download.cancel();loadingJob?.cancel()}){Text("Приостановить")}}
                                else OutlinedButton(onClick={startDownload()},enabled=!generating){Text("Скачать локальную модель · 491 МБ")}
                            }
                            item{Row(verticalAlignment=Alignment.CenterVertically){Text("Озвучивать голосовые ответы",Modifier.weight(1f));Switch(voiceAuto,{voiceAuto=it;voicePrefs.edit().putBoolean("auto",it).apply()})}}
                            item{
                                Text("Озвучивание всегда использует выбранный голос ALEX PRO.",color=sub,fontSize=12.sp)
                                Text("Голос ALEX PRO",fontWeight=FontWeight.SemiBold)
                                OutlinedButton(onClick={showVoices=true},modifier=Modifier.fillMaxWidth(),enabled=!listen&&!generating&&!voiceBusy){Text(selectedVoice.title+"  ▾")}
                                if(selectedVoice !in installedVoices)Text("Общий речевой движок: около 145 МБ один раз. Используется только выбранный голос.",color=sub,fontSize=13.sp)
                                Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){
                                    if(voiceBusy)TextButton(onClick={conversation=false;stopSpeech();speechMessage="Остановлено"}){Text("Остановить")}
                                    else{
                                        if(selectedVoice !in installedVoices)TextButton(onClick={installVoice()},enabled=!listen&&!generating){Text("Подготовить голос")}
                                        TextButton(onClick={previewVoice(selectedVoice)},enabled=!listen&&!generating){Text("Прослушать")}
                                    }
                                }
                                Text("Скорость речи · ${(speechRate*100).roundToInt()}%",color=sub)
                                Slider(value=speechRate,onValueChange={speechRate=it;voicePrefs.edit().putFloat("neural_rate",it).apply()},valueRange=.75f..1.15f,enabled=!voiceBusy)
                                if(speechMessage.isNotBlank())Text(speechMessage,color=sub,fontSize=13.sp)
                            }
                            item{Text("Режим ответа",fontWeight=FontWeight.SemiBold);Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("Авто","Быстро","Умно").forEach{m->FilterChip(m==mode,{chooseMode(m)},{Text(m)},enabled=!generating)}}}
                            item{
                                Text("Обновления",fontWeight=FontWeight.SemiBold)
                                Row(verticalAlignment=Alignment.CenterVertically){Text("Автоматически скачивать",Modifier.weight(1f));Switch(autoUpdate,{autoUpdate=it;updatePrefs.edit().putBoolean("auto",it).apply();if(it)checkUpdates()})}
                                if(updateBusy&&updateProgress>=0){LinearProgressIndicator(progress={updateProgress/100f},modifier=Modifier.fillMaxWidth());Text("$updateProgress%")}
                                if(updateText.isNotBlank())Text(updateText,color=sub,fontSize=13.sp)
                                if(updateFile!=null)Button(onClick={installUpdate()},enabled=!updateBusy){Text("Установить обновление")}
                                else OutlinedButton(onClick={checkUpdates(true)},enabled=!updateBusy){Text("Проверить обновления")}
                            }
                            item{Text("О приложении",fontWeight=FontWeight.SemiBold);Text("ALEX PRO $appVersion\nСоздатель проекта: Юрий",color=sub)}
                        }
                    }
                }
            }
        }
        if(updateDialog)AlertDialog(onDismissRequest={updateDialog=false},title={Text(if(updateFile!=null)"Доступно обновление" else "Обновления")},text={Text(if(updateFile!=null)"ALEX PRO "+availableUpdate?.version+"\n"+updateText else updateText)},confirmButton={TextButton(onClick={if(updateFile!=null)installUpdate() else updateDialog=false}){Text(if(updateFile!=null)"Установить" else "OK")}},dismissButton={if(updateFile!=null)TextButton(onClick={updateDialog=false}){Text("Позже")}})
        if(showModels)AlertDialog(onDismissRequest={showModels=false},title={Text("Модель Groq")},text={
            LazyColumn(Modifier.heightIn(max=420.dp)){
                items(listOf("")+models){m->
                    Row(verticalAlignment=Alignment.CenterVertically){
                        RadioButton(selectedModel==m,onClick={selectedModel=m;cloudPrefs.edit().putString("model",m).apply();showModels=false})
                        Text(if(m.isEmpty())"Автоматически" else m,modifier=Modifier.weight(1f))
                    }
                }
            }
        },confirmButton={TextButton(onClick={showModels=false}){Text("Закрыть")}})
        if(showVoices)AlertDialog(onDismissRequest={stopSpeech();showVoices=false},title={Text("Выбор голоса")},text={
            LazyColumn(Modifier.heightIn(max=420.dp)){
                item{Text("До загрузки движка воспроизводится образец. После загрузки — тот же голос, что и в ответах.",color=sub,fontSize=12.sp,modifier=Modifier.padding(bottom=8.dp))}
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
            Column(Modifier.padding(14.dp)){Text(if(own)"Вы" else "ALEX PRO",color=if(own)sub else blue,fontSize=12.sp,fontWeight=FontWeight.Medium);Spacer(Modifier.height(6.dp));SelectionContainer{Text(if(own)buildAnnotatedString{append(m.text)}else formattedAnswer(if(isPartial)m.text else AnswerFormatting.finish(m.text)),color=Color.White,fontSize=16.sp,lineHeight=24.sp)}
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
    val markup=Regex("""\*\*(.+?)\*\*|__(.+?)__""",RegexOption.DOT_MATCHES_ALL)
    var pos=0
    for(match in markup.findAll(text)){
        append(AnswerFormatting.plain(text.substring(pos,match.range.first),trim=false))
        withStyle(SpanStyle(fontWeight=FontWeight.Bold)){append(AnswerFormatting.plain(match.groupValues[1].ifBlank{match.groupValues[2]}))}
        pos=match.range.last+1
    }
    val tail=text.substring(pos)
    append(AnswerFormatting.plain(tail,trim=false))
}
