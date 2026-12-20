package ru.alexpro.mobile

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.RecognitionListener
import android.Manifest
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.os.Build
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.json.JSONArray
import android.os.SystemClock
import java.util.Locale
import java.util.concurrent.TimeUnit

private val bg = Color(0xFF131321)
private val panel = Color(0xFF24243A)
private val accent = Color(0xFFB9A2FF)
private val muted = Color(0xFFB0AEC5)
private data class ThreadInfo(val id:String,val title:String)
private data class Message(val role:String,val content:String)
private class ApiException(val status:Int,message:String,val authExpired:Boolean=false):Exception(message)
private class PublicApi(context:Context) {
    private val prefs=context.getSharedPreferences("alex_public_v2",Context.MODE_PRIVATE)
    private val client=OkHttpClient.Builder().connectTimeout(8,TimeUnit.SECONDS).readTimeout(15,TimeUnit.SECONDS).writeTimeout(10,TimeUnit.SECONDS).callTimeout(20,TimeUnit.SECONDS)
        .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false).build()
    val server:String get()=prefs.getString("server","https://alexpro.keendns.netcraze.club")!!.trimEnd('/')
    var token:String
        get()=prefs.getString("session","")!!
        private set(value){prefs.edit().putString("session",value).commit()}
    var lastChat:String
        get()=prefs.getString("last_chat","")!!
        set(value){prefs.edit().putString("last_chat",value).apply()}
    fun clear(){prefs.edit().remove("session").remove("last_chat").remove("cached_state").remove("cached_chat").commit()}
    fun cached(key:String):JSONObject? = runCatching{JSONObject(prefs.getString(key,"") ?: "")}.getOrNull()
    fun cache(key:String,value:JSONObject){val json=value.toString();if(json.length<=500000)prefs.edit().putString(key,json).apply() else prefs.edit().remove(key).apply()}
    suspend fun get(path:String):JSONObject {
        for(attempt in 0..2){
            try{return call(path)}catch(e:Exception){
                if(e is CancellationException || !(e is java.io.IOException || (e is ApiException && e.status in listOf(502,503,504))) || attempt==2)throw e
                delay(500L*(attempt+1))
            }
        }
        error("Нет подключения")
    }
    suspend fun call(path:String,body:JSONObject?=null,auth:Boolean=true):JSONObject=suspendCancellableCoroutine{continuation->
        val b=Request.Builder().url(server+path).header("Accept","application/json")
        if(auth && token.isNotBlank())b.header("Authorization","Bearer "+token)
        if(body!=null)b.post(body.toString().toRequestBody("application/json".toMediaType()))
        val request=client.newCall(b.build())
        continuation.invokeOnCancellation{request.cancel()}
        request.enqueue(object:Callback{
            override fun onFailure(call:Call,e:java.io.IOException){if(continuation.isActive)continuation.resumeWith(Result.failure(e))}
            override fun onResponse(call:Call,response:Response){
                val result=runCatching{response.use{r->
                    val data=runCatching{JSONObject(r.body?.string().orEmpty())}.getOrElse{throw ApiException(r.code,"Сервер вернул не JSON: HTTP "+r.code)}
                    if(!r.isSuccessful)throw ApiException(r.code,data.optString("error","Ошибка HTTP "+r.code),auth && r.code==401 && (data.optString("code")=="auth_required" || data.optString("error")=="Войдите в аккаунт."))
                    data
                }}
                if(continuation.isActive)continuation.resumeWith(result)
            }
        })
    }
    suspend fun login(name:String,pw:String,invite:String,register:Boolean){
        val h=call("/health",auth=false)
        require(h.optString("service")=="ALEX PRO Public"){"Это не сервер ALEX PRO Public"}
        val r=call(if(register)"/api/register" else "/api/login",JSONObject().put("name",name).put("password",pw).put("invite",invite),false)
        clear();token=r.getString("token")
    }
}
class RemoteActivity:ComponentActivity(){
    override fun onCreate(savedInstanceState:Bundle?){super.onCreate(savedInstanceState);setContent{AlexPublicApp()}}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable private fun AlexPublicApp(){
    val context=LocalContext.current
    val api=remember{PublicApi(context)}
    val scope=rememberCoroutineScope()
    val initialState=remember{if(api.token.isNotBlank())api.cached("cached_state")else null}
    val initialChat=remember{if(api.token.isNotBlank())api.cached("cached_chat")else null}
    fun parseThreads(d:JSONObject?):List<ThreadInfo>{val a=d?.optJSONArray("chats")?:JSONArray();return (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{c->ThreadInfo(c.optString("id"),c.optString("title"))}}}
    fun parseMessages(d:JSONObject?):List<Message>{val a=d?.optJSONArray("messages")?:JSONArray();return (0 until a.length()).mapNotNull{a.optJSONObject(it)?.let{m->Message(m.optString("role"),m.optString("content"))}}}
    var signedIn by remember{mutableStateOf(api.token.isNotBlank())}
    var online by remember{mutableStateOf(false)}
    var connecting by remember{mutableStateOf(false)}
    var actionJob by remember{mutableStateOf<Job?>(null)}
    var login by remember{mutableStateOf("")}
    var password by remember{mutableStateOf("")}
    var invite by remember{mutableStateOf("")}
    var register by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    var user by remember{mutableStateOf(initialState?.optString("name").orEmpty())}
    var busy by remember{mutableStateOf(false)}
    var currentJob by remember{mutableStateOf("")}
    var stopping by remember{mutableStateOf(false)}
    var partial by remember{mutableStateOf("")}
    var mode by remember{mutableStateOf("auto")}
    var threads by remember{mutableStateOf(parseThreads(initialState))}
    var messages by remember{mutableStateOf(parseMessages(initialChat))}
    var active by remember{mutableStateOf(initialChat?.optString("cached_id").orEmpty())}
    var input by remember{mutableStateOf("")}
    var memory by remember{mutableStateOf(initialState?.optString("memory").orEmpty())}
    var memoryDialog by remember{mutableStateOf(false)}
    var autoVoice by remember{mutableStateOf(false)}
    var tts by remember{mutableStateOf<TextToSpeech?>(null)}
    val drawer=rememberDrawerState(DrawerValue.Closed)
    val list=rememberLazyListState()
    val updater=remember{AlexUpdater(context.applicationContext)}
    var update by remember{mutableStateOf<MobileUpdate?>(null)}
    var showUpdate by remember{mutableStateOf(false)}
    var updating by remember{mutableStateOf(false)}
    var progress by remember{mutableIntStateOf(0)}
    var updateStatus by remember{mutableStateOf("")}
    var checking by remember{mutableStateOf(false)}
    fun checkUpdate(manual:Boolean=false){
        if(checking || updating)return
        checking=true
        scope.launch{
            try{update=updater.check(api.server);showUpdate=update!=null;if(manual&&update==null)updateStatus="Уже установлена последняя версия."}
            catch(e:Exception){if(manual)updateStatus=e.message?:"Проверка обновлений недоступна"}
            finally{checking=false}
        }
    }
    DisposableEffect(Unit){
        val engine=TextToSpeech(context){if(it==TextToSpeech.SUCCESS)tts?.language=Locale("ru","RU")}
        tts=engine
        onDispose{engine.shutdown()}
    }
    fun speak(text:String){if(text.isNotBlank())tts?.speak(text.take(TextToSpeech.getMaxSpeechInputLength()),TextToSpeech.QUEUE_FLUSH,null,"alex")}
    fun clear(){api.clear();signedIn=false;online=false;threads=emptyList();messages=emptyList();active="";input="";memory="";user="";tts?.stop()}
    fun report(e:Exception){
        if(e is TimeoutCancellationException){online=false;status="Сервер временно недоступен";return}
        if(e is CancellationException)throw e
        if(e is ApiException && e.authExpired){clear();status="Срок входа истёк. Войдите снова.";return}
        if(e is java.io.IOException || (e is ApiException && e.status in listOf(502,503,504)))online=false
        status=when(e){
            is java.net.UnknownHostException -> "Сервер не найден. Проверьте интернет."
            is javax.net.ssl.SSLException -> "Ошибка защищённого соединения"
            is java.net.ConnectException -> "Сервер недоступен"
            is java.io.InterruptedIOException -> "Сервер временно недоступен"
            is java.io.IOException -> "Связь потеряна. Повторите подключение."
            else -> e.message?:"Ошибка соединения"
        }
    }
    suspend fun refresh(){
        val d=api.get("/api/state")
        user=d.getString("name");memory=d.optString("memory")
        threads=parseThreads(d);api.cache("cached_state",d)
    }
    suspend fun load(id:String):JSONObject{
        val d=api.get("/api/chats/"+id)
        active=id;api.lastChat=id
        messages=parseMessages(d)
        api.cache("cached_chat",JSONObject(d.toString()).put("cached_id",id))
        return d
    }
    suspend fun waitJob(id:String,job:String,readAloud:Boolean){
        currentJob=job
        partial=""
        try{
            val deadline=SystemClock.elapsedRealtime()+660000L
            while(SystemClock.elapsedRealtime()<deadline){
                val j=try{api.get("/api/jobs/"+job)}catch(e:Exception){
                    if(e is java.io.IOException || (e is ApiException && e.status in listOf(502,503,504))){online=false;throw e}
                    throw e
                }
                online=true
                val elapsed=j.optLong("elapsed_ms",j.optLong("duration_ms"))/1000.0
                val elapsedText=String.format(Locale.US,"%.1f с",elapsed)
                when(j.getString("status")){
                    "done"->{load(id);online=true;status="Ответ готов · "+elapsedText;threads=threads.map{if(it.id==id && it.title=="Новый чат")it.copy(title=messages.firstOrNull{m->m.role=="user"}?.content?.take(45)?:it.title)else it};if(readAloud)speak(messages.lastOrNull{it.role=="assistant"}?.content.orEmpty());return}
                    "cancelled"->{load(id);online=true;status="Остановлено · "+elapsedText;return}
                    "interrupted"->{load(id);online=true;status=j.optString("error","Ответ прерван");return}
                    "error"->{load(id);error(j.optString("error","Нейросеть не ответила"))}
                    else->{
                        partial=j.optString("partial")
                        val q=j.optString("question")
                        if(q.isNotBlank() && messages.lastOrNull()!=Message("user",q))messages=messages+Message("user",q)
                        status=if(stopping)"Останавливаю…" else if(j.getString("status")=="queued")"В очереди · "+elapsedText else "ALEX PRO отвечает · "+elapsedText
                    }
                }
                delay(900)
            }
            status="Ответ ещё готовится на сервере. Нажмите ↻ для проверки."
        } finally {currentJob="";partial="";stopping=false}
    }
    fun stop(){
        val id=currentJob
        if(id.isBlank()||stopping)return
        stopping=true
        scope.launch{try{api.call("/api/jobs/"+id+"/stop",JSONObject())}catch(e:Exception){stopping=false;report(e)}}
    }
    suspend fun open(id:String){
        val d=load(id);val job=d.optJSONObject("job")
        if(job!=null && job.optString("status") in listOf("queued","running"))waitJob(id,job.getString("id"),false)
    }
    suspend fun newChat(){val d=api.call("/api/chats",JSONObject());refresh();open(d.getString("id"))}
    suspend fun enter(){
        connecting=true;status="Подключение…"
        val d=try{withTimeout(60000L){
            refresh()
            val id=threads.firstOrNull{it.id==api.lastChat}?.id?:threads.firstOrNull()?.id
                ?:api.call("/api/chats",JSONObject()).getString("id")
            val result=load(id)
            if(threads.none{it.id==id}){threads=threads+ThreadInfo(id,"Новый чат")}
            signedIn=true;online=true;status="Подключено"
            result
        }}finally{connecting=false}
        val pending=d.optJSONObject("job")
        if(pending!=null && pending.optString("status") in listOf("queued","running"))waitJob(active,pending.getString("id"),false)
    }
    fun action(block:suspend ()->Unit){
        if(busy)return
        busy=true
        actionJob=scope.launch{try{block()}catch(e:Exception){report(e)}finally{busy=false;connecting=false}}
    }
    fun detach(){
        actionJob?.cancel();online=false;status="Подключение остановлено. Чаты сохранены."
    }
    LaunchedEffect(Unit){
        if(api.token.isNotBlank())action{enter()}
        checkUpdate()
        while(isActive){delay(15000);if(signedIn&&!online&&!busy)action{enter()}}
    }
    fun send(raw:String){
        val q=raw.trim()
        if(!signedIn||!online||active.isBlank()||busy||q.isBlank())return
        action{
            val id=active
            val result=api.call("/api/chat",JSONObject().put("chat",id).put("message",q).put("mode",mode))
            input="";messages=messages+Message("user",q)
            waitJob(id,result.getString("id"),autoVoice)
        }
    }
    var voiceOpen by remember{mutableStateOf(false)}
    var voiceText by remember{mutableStateOf("")}
    var voiceStatus by remember{mutableStateOf("")}
    var recognizer by remember{mutableStateOf<SpeechRecognizer?>(null)}
    fun closeVoice(){recognizer?.cancel();recognizer?.destroy();recognizer=null;voiceOpen=false}
    fun startVoice(){
        if(busy||voiceOpen)return
        if(!SpeechRecognizer.isRecognitionAvailable(context)){status="Распознавание речи недоступно";return}
        tts?.stop()
        voiceOpen=true;voiceText="";voiceStatus="Слушаю…"
        try{
            val r=SpeechRecognizer.createSpeechRecognizer(context)
            recognizer=r
            r.setRecognitionListener(object:RecognitionListener{
                override fun onReadyForSpeech(params:Bundle?){if(recognizer===r)voiceStatus="Говори, я слушаю"}
                override fun onBeginningOfSpeech(){}
                override fun onRmsChanged(rmsdB:Float){}
                override fun onBufferReceived(buffer:ByteArray?){}
                override fun onEndOfSpeech(){if(recognizer===r)voiceStatus="Распознаю…"}
                override fun onError(error:Int){if(recognizer===r){voiceStatus="Не удалось распознать речь. Попробуйте снова.";recognizer=null;r.destroy()}}
                override fun onResults(results:Bundle?){
                    if(recognizer!==r)return
                    val words=results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()
                    recognizer=null;r.destroy();voiceOpen=false
                    if(words.isNotBlank()){if(autoVoice)send(words)else input=(input+" "+words).trim()}else status="Речь не распознана"
                }
                override fun onPartialResults(partialResults:Bundle?){if(recognizer===r)voiceText=partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull().orEmpty()}
                override fun onEvent(eventType:Int,params:Bundle?){}
            })
            r.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE,"ru-RU").putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,true).putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE,context.packageName))
        }catch(e:Exception){closeVoice();status="Голосовой ввод недоступен"}
    }
    val micPermission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)startVoice()else status="Разрешите доступ к микрофону"}
    DisposableEffect(Unit){onDispose{recognizer?.cancel();recognizer?.destroy()}}
    LaunchedEffect(messages.size,partial){if(active.isNotBlank()&&(messages.isNotEmpty()||partial.isNotBlank()))list.scrollToItem((messages.size-1+if(partial.isNotBlank())1 else 0).coerceAtLeast(0))}
    MaterialTheme(colorScheme=darkColorScheme(primary=accent,background=bg,surface=panel)){
        if(!signedIn){
            Scaffold(containerColor=bg,topBar={TopAppBar(title={Text("ALEX PRO",fontWeight=FontWeight.Bold)},actions={TextButton(onClick={checkUpdate(true)}){Text("Обновления")}},colors=TopAppBarDefaults.topAppBarColors(containerColor=bg))}){pad->
                LazyColumn(Modifier.fillMaxSize().padding(pad).imePadding(),contentPadding=PaddingValues(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)){
                    item{Text(if(register)"Создать аккаунт" else "С возвращением",style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.Bold)}
                    item{Text("Вход в личный аккаунт ALEX PRO",color=muted)}
                    item{OutlinedTextField(login,{login=it},label={Text("Логин")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)}
                    item{OutlinedTextField(password,{password=it},label={Text("Пароль")},visualTransformation=PasswordVisualTransformation(),singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)}
                    if(register)item{OutlinedTextField(invite,{invite=it},label={Text("Код приглашения")},singleLine=true,modifier=Modifier.fillMaxWidth(),enabled=!busy)}
                    item{Button(modifier=Modifier.fillMaxWidth(),enabled=!busy&&login.isNotBlank()&&password.length>=10,onClick={action{status="Вход…";withTimeout(60000L){api.login(login.trim(),password,invite,register)};password="";invite="";signedIn=true;enter();checkUpdate()}}){Text(if(busy)"Подключаюсь…" else if(register)"Зарегистрироваться" else "Войти")}}
                    item{TextButton(enabled=!busy,onClick={register=!register;status=""}){Text(if(register)"Уже есть аккаунт" else "Создать аккаунт")}}
                    item{Text(status,color=muted)}
                }
            }
        }else{
            ModalNavigationDrawer(drawerState=drawer,gesturesEnabled=!busy,drawerContent={
                ModalDrawerSheet{
                    Text(user,Modifier.padding(20.dp),style=MaterialTheme.typography.headlineSmall)
                    Button(enabled=online&&!busy,onClick={action{newChat();drawer.close()}},modifier=Modifier.padding(12.dp)){Text("+ Новый чат")}
                    LazyColumn(Modifier.weight(1f)){items(threads){c->NavigationDrawerItem(label={Text(c.title,maxLines=2)},selected=active==c.id,onClick={action{drawer.close();open(c.id)}})}}
                    TextButton(enabled=online&&!busy,onClick={memoryDialog=true}){Text("Память")}
                    TextButton(onClick={checkUpdate(true)}){Text("Проверить обновления")}
                    TextButton(enabled=!busy,onClick={action{try{api.call("/api/logout",JSONObject())}finally{clear();drawer.close()}}}){Text("Выйти")}
                }
            }){
                Scaffold(containerColor=bg,topBar={
                    TopAppBar(title={Column{Text("ALEX PRO",fontWeight=FontWeight.Bold);Text(status,style=MaterialTheme.typography.labelSmall,color=muted,maxLines=1)}},
                        navigationIcon={TextButton(onClick={scope.launch{drawer.open()}}){Text("☰")}},
                        actions={if(connecting)TextButton(onClick={detach()}){Text("Отмена")}else TextButton(enabled=!busy,onClick={action{enter()}}){Text("↻")}},
                        colors=TopAppBarDefaults.topAppBarColors(containerColor=bg))
                },bottomBar={
                    Column(Modifier.imePadding().padding(10.dp),verticalArrangement=Arrangement.spacedBy(6.dp)){
                        Row(verticalAlignment=Alignment.CenterVertically){
                            OutlinedTextField(input,{input=it.take(6000)},modifier=Modifier.weight(1f),placeholder={Text("Спроси ALEX PRO…")},maxLines=4,enabled=!busy)
                            Spacer(Modifier.width(6.dp));if(currentJob.isNotBlank())Button(enabled=!stopping,onClick={stop()}){Text("Стоп")}else Button(enabled=online&&!busy&&active.isNotBlank()&&input.isNotBlank(),onClick={send(input)}){Text("→")}
                        }
                        Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)){
                            OutlinedButton(enabled=!busy,onClick={if(ContextCompat.checkSelfPermission(context,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)startVoice()else micPermission.launch(Manifest.permission.RECORD_AUDIO)}){Text("🎙 Голос")}
                            OutlinedButton(onClick={speak(messages.lastOrNull{it.role=="assistant"}?.content.orEmpty())}){Text("Озвучить")}
                        }
                        Row(horizontalArrangement=Arrangement.spacedBy(6.dp)){listOf("auto" to "Авто","fast" to "Быстро","smart" to "Умно").forEach{(key,label)->FilterChip(selected=mode==key,onClick={mode=key},label={Text(label)},enabled=!busy)}}
                        Row(verticalAlignment=Alignment.CenterVertically){Text("Голосовой диалог",Modifier.weight(1f));Switch(autoVoice,{autoVoice=it;if(!it)tts?.stop()})}
                    }
                }){pad->
                    LazyColumn(state=list,modifier=Modifier.fillMaxSize().padding(pad),contentPadding=PaddingValues(12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
                        if(!online||connecting)item{Column(verticalArrangement=Arrangement.spacedBy(12.dp)){Text(if(connecting)"Подключаюсь…" else "Нет подключения",style=MaterialTheme.typography.headlineSmall);Text(status,color=muted);if(connecting)OutlinedButton(onClick={detach()}){Text("Отмена")}else Button(enabled=!busy,onClick={action{enter()}}){Text("Повторить подключение")}}};if(online&&messages.isEmpty())item{Text("Чем могу помочь, "+user+"?",style=MaterialTheme.typography.headlineMedium,modifier=Modifier.padding(top=45.dp))}
                        items(messages){msg->
                            Column(Modifier.fillMaxWidth(),horizontalAlignment=if(msg.role=="user")Alignment.End else Alignment.Start){
                                Surface(color=if(msg.role=="user")Color(0xFF493B7A) else panel,shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth(.92f)){
                                    Column(Modifier.padding(14.dp)){Text(if(msg.role=="user")"Вы" else "ALEX PRO",color=muted,style=MaterialTheme.typography.labelSmall);SelectionContainer{Text(msg.content)}}
                                }
                            }
                        }
                        if(partial.isNotBlank())item{Surface(color=panel,shape=RoundedCornerShape(18.dp),modifier=Modifier.fillMaxWidth(.92f)){Column(Modifier.padding(14.dp)){Text("ALEX PRO",color=muted);SelectionContainer{Text(partial)}}}}
                        if(busy)item{Column{LinearProgressIndicator(Modifier.fillMaxWidth());if(!connecting)TextButton(onClick={detach()}){Text("Прекратить ожидание")}}}
                    }
                }
            }
        }
        if(voiceOpen)AlertDialog(onDismissRequest={closeVoice()},title={Text("ALEX PRO · Голос")},text={Column(verticalArrangement=Arrangement.spacedBy(12.dp)){Text(voiceStatus);if(voiceText.isNotBlank())Text(voiceText);if(recognizer!=null)LinearProgressIndicator(Modifier.fillMaxWidth())}},confirmButton={TextButton(onClick={if(recognizer!=null){recognizer?.stopListening();voiceStatus="Распознаю…"}else closeVoice()}){Text("Готово")}},dismissButton={TextButton(onClick={closeVoice()}){Text("Отмена")}})
        if(memoryDialog)AlertDialog(onDismissRequest={memoryDialog=false},title={Text("Личная память")},text={OutlinedTextField(memory,{memory=it.take(4000)},minLines=4)},confirmButton={TextButton(onClick={memoryDialog=false;action{api.call("/api/memory",JSONObject().put("memory",memory));status="Память сохранена"}}){Text("Сохранить")}},dismissButton={TextButton(onClick={memoryDialog=false}){Text("Отмена")}})
        if(showUpdate&&update!=null)AlertDialog(onDismissRequest={if(!updating)showUpdate=false},title={Text("Доступно обновление")},text={Column{Text("ALEX PRO "+update?.version);if(updating){LinearProgressIndicator(progress={progress/100f},modifier=Modifier.fillMaxWidth());Text("$progress%")}}},confirmButton={TextButton(enabled=!updating,onClick={val u=update?:return@TextButton;scope.launch{updating=true;try{val apk=updater.download(u){progress=it};showUpdate=false;updater.install(context,apk)}catch(e:Exception){updateStatus=e.message?:"Ошибка обновления"}finally{updating=false}}}){Text("Обновить")}},dismissButton={TextButton(enabled=!updating,onClick={showUpdate=false}){Text("Позже")}})
        if(updateStatus.isNotBlank())AlertDialog(onDismissRequest={updateStatus=""},title={Text("Обновления")},text={Text(updateStatus)},confirmButton={TextButton(onClick={updateStatus=""}){Text("OK")}})
    }
}
