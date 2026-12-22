package ru.alexpro.mobile

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import android.net.Uri
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.TimeUnit

private val Navy = Color(0xFF101522)
private val Panel = Color(0xFF1D2638)
private val Blue = Color(0xFF29466F)
private val TextMain = Color(0xFFEAF0FA)
private val TextMuted = Color(0xFFAAB8CC)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AlexApp() }
    }
}

data class ChatMessage(val role: String, val content: String)
data class ChatThread(val title: String, val messages: List<ChatMessage>, val id: String = java.util.UUID.randomUUID().toString())

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlexApp() {
    val context = LocalContext.current
    val api = remember { AlexApi(context) }
    val scope = rememberCoroutineScope()
    var chats by remember { mutableStateOf(listOf(ChatThread("Новый чат", emptyList()))) }
    var active by remember { mutableIntStateOf(0) }
    var memory by remember { mutableStateOf("") }
    var model by remember { mutableStateOf("") }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var input by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Подключение к ALEX PRO…") }
    var showSettings by remember { mutableStateOf(false) }
    var showMemory by remember { mutableStateOf(false) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var showAbout by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            try { val content = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { stream -> val bytes = stream.readBytesLimited(); require(bytes.size <= 65536) { "Файл больше 64 КБ" }; bytes.toString(Charsets.UTF_8) } ?: error("Файл недоступен") }; input += "\n" + content } catch (e: Exception) { status = e.message ?: "Ошибка файла" }
        }
    }
    var tts by remember { mutableStateOf<TextToSpeech?>(null) }
    DisposableEffect(Unit) {
        val engine = TextToSpeech(context) { tts?.language = Locale("ru", "RU") }
        tts = engine
        onDispose { engine.shutdown() }
    }
    fun updateActive(newMessages: List<ChatMessage>) {
        val copy = chats.toMutableList()
        val old = copy.getOrNull(active) ?: ChatThread("Новый чат", emptyList())
        copy[active] = old.copy(messages = newMessages)
        chats = copy
    }
    fun persist() {
        scope.launch {
            try {
                api.saveMemory(memory)
                status = "Память сохранена"
            } catch (e: Exception) { status = "Сохранение: ${e.message}" }
        }
    }
    fun connect() {
        scope.launch {
            status = "Подключаюсь…"
            try {
                val state = api.getState()
                val list = state.optJSONArray("chats")
                if (list != null && list.length() > 0) {
                    chats = (0 until list.length()).map { i ->
                        val c = list.getJSONObject(i); val a = c.optJSONArray("messages") ?: JSONArray()
                        ChatThread(c.optString("title", "Чат"), (0 until a.length()).map { j ->
                            val m = a.getJSONObject(j); ChatMessage(m.optString("role"), m.optString("content"))
                        }, c.getString("id"))
                    }
                    active = 0
                }
                memory = state.optString("memory", "")
                models = api.getModels()
                require(models.isNotEmpty()) { "Нет доступных моделей" }
                if (model !in models) model = models.first()
                status = "Подключено · ${models.size} моделей"
            } catch (e: Exception) { status = "Нет соединения: ${e.message}" }
        }
    }
    LaunchedEffect(Unit) { connect() }

    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val spoken = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!spoken.isNullOrBlank()) input = (input + " " + spoken).trim()
    }

    LaunchedEffect(active, chats.getOrNull(active)?.messages?.size, busy) { val count = chats.getOrNull(active)?.messages?.size ?: 0; if (count > 0) listState.scrollToItem(count - 1) }
    MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF8CB8F4), background = Navy, surface = Panel)) {
        ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = !busy, drawerContent = {
            ModalDrawerSheet(drawerContainerColor = Panel) {
                Text("ALEX PRO", modifier = Modifier.padding(24.dp), style = MaterialTheme.typography.headlineSmall)
                Button(enabled = !busy, onClick = { chats = chats + ChatThread("Новый чат", emptyList()); active = chats.lastIndex; scope.launch { drawer.close() } }, modifier = Modifier.padding(16.dp)) { Text("+ Новый чат") }
                LazyColumn(Modifier.weight(1f)) { itemsIndexed(chats) { index, thread -> NavigationDrawerItem(label = { Text(thread.title) }, selected = active == index, onClick = { if (!busy) { active = index; scope.launch { drawer.close() } } }) } }
                TextButton(enabled = !busy, onClick = { showMemory = true }) { Text("Память") }
                TextButton(enabled = !busy, onClick = { showSettings = true }) { Text("Настройки") }
                TextButton(onClick = { showAbout = true }) { Text("О приложении") }
            }
        }) {
        Scaffold(containerColor = Navy, topBar = {
            TopAppBar(navigationIcon = { TextButton(onClick = { scope.launch { drawer.open() } }) { Text("☰") } }, title = { Column { Text("ALEX PRO", fontWeight = FontWeight.Bold); Text(status, style = MaterialTheme.typography.labelSmall, color = TextMuted, maxLines = 1) } }, actions = { TextButton(enabled = !busy, onClick = { showSettings = true }) { Text("⚙") } }, colors = TopAppBarDefaults.topAppBarColors(containerColor = Navy, titleContentColor = TextMain))
        }, bottomBar = {
            Column(Modifier.background(Navy).padding(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(value = input, onValueChange = { input = it }, modifier = Modifier.weight(1f), placeholder = { Text("Спроси ALEX PRO…") }, enabled = !busy, maxLines = 4)
                    Spacer(Modifier.width(8.dp))
                    Button(enabled = !busy && input.isNotBlank() && model.isNotBlank(), onClick = {
                        val q = input.trim(); if (q.toByteArray(Charsets.UTF_8).size > 12000) { status = "Сообщение слишком большое"; return@Button }; input = ""
                        val old = chats[active]
                        val msgs = old.messages + ChatMessage("user", q)
                        val updated = chats.toMutableList(); updated[active] = old.copy(title = if (old.messages.isEmpty()) q.take(32) else old.title, messages = msgs); chats = updated
                        busy = true
                        scope.launch {
                            try {
                                var partial = ""
                                val reply = api.chat(model, old.id, q) { partial = it; updateActive(msgs + ChatMessage("assistant", partial)) }
                                updateActive(msgs + ChatMessage("assistant", reply))
                                status = "Ответ сохранён"
                            } catch (e: Exception) { updateActive(old.messages); input = q; status = "Ошибка: ${e.message}" }
                            finally { busy = false }
                        }
                    }) { Text(if (busy) "…" else "Отправить") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(onClick = { val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ru-RU").putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM); runCatching { speechLauncher.launch(intent) }.onFailure { status = "Голосовой ввод недоступен" } }) { Text("Голос") }
                    OutlinedButton(onClick = { val last = chats.getOrNull(active)?.messages?.lastOrNull { it.role == "assistant" }; if (last != null) tts?.speak(last.content, TextToSpeech.QUEUE_FLUSH, null, "alex-reply") }) { Text("Озвучить") }
                    Spacer(Modifier.weight(1f))
                    TextButton(enabled = !busy, onClick = { picker.launch(arrayOf("text/*", "application/json")) }) { Text("Файл") }
                }
            }
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding)) {
                val current = chats.getOrNull(active)
                LazyColumn(state = listState, modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(bottom = 16.dp)) {
                    if (current?.messages.isNullOrEmpty()) item { Column(Modifier.fillMaxWidth().padding(top = 72.dp), horizontalAlignment = Alignment.CenterHorizontally) { Text("ALEX PRO", style = MaterialTheme.typography.headlineLarge, color = TextMain); Text("Чем могу помочь?", color = TextMuted); TextButton(enabled = !busy, onClick = { showSettings = true }) { Text("Настройки модели") } } }
                    itemsIndexed(current?.messages ?: emptyList()) { _, msg ->
                        Column(Modifier.fillMaxWidth(), horizontalAlignment = if (msg.role == "user") Alignment.End else Alignment.Start) {
                            Surface(color = if (msg.role == "user") Blue else Panel, shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth(0.92f)) {
                                Column(Modifier.padding(14.dp)) {
                                    Text(if (msg.role == "user") "Вы" else "ALEX PRO", color = TextMuted, style = MaterialTheme.typography.labelSmall)
                                    Spacer(Modifier.height(5.dp)); SelectionContainer { Text(msg.content, color = TextMain) }
                                }
                            }
                        }
                    }
                    if (busy) item { Text("ALEX PRO думает…", color = TextMuted, modifier = Modifier.padding(8.dp)) }
                }
            }
        }
        }
    if (showAbout) AlertDialog(onDismissRequest = { showAbout = false }, title = { Text("ALEX PRO Mobile 1.1") }, text = { Column { Text("Персональный ИИ · Облако"); TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/the_real_aleksandrovich"))) }) { Text("Создатель") }; TextButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/personalpro24-rgb/ALEX-PRO-MOBILE/releases"))) }) { Text("Проверить обновления") } } }, confirmButton = { TextButton(onClick = { showAbout = false }) { Text("Закрыть") } })
    if (showSettings) AlertDialog(onDismissRequest = { showSettings = false }, title = { Text("Модель ИИ") }, text = {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            var expanded by remember { mutableStateOf(false) }
            Box { TextButton(onClick = { expanded = true }) { Text("Модель: $model") }; DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) { models.forEach { m -> DropdownMenuItem(text = { Text(m) }, onClick = { model = m; expanded = false }) } } }
            Text("Авторизация автоматическая. Ключ не требуется.", style = MaterialTheme.typography.bodySmall, color = TextMuted)
        }
    }, confirmButton = { TextButton(onClick = { showSettings = false; connect() }) { Text("Обновить список моделей") } }, dismissButton = { TextButton(onClick = { showSettings = false }) { Text("Отмена") } })
    if (showMemory) AlertDialog(onDismissRequest = { showMemory = false }, title = { Text("Постоянная память") }, text = {
        OutlinedTextField(memory, { memory = it }, minLines = 5, maxLines = 10, label = { Text("Факты и предпочтения") })
    }, confirmButton = { TextButton(onClick = { showMemory = false; persist() }) { Text("Сохранить") } }, dismissButton = { TextButton(onClick = { showMemory = false }) { Text("Закрыть") } })
}

}

private fun java.io.InputStream.readBytesLimited(): ByteArray { val out = java.io.ByteArrayOutputStream(); val buf = ByteArray(4096); while (out.size() <= 65536) { val n = read(buf, 0, minOf(buf.size, 65537 - out.size())); if (n <= 0) break; out.write(buf, 0, n) }; return out.toByteArray() }
