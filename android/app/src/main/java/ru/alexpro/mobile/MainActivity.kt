package ru.alexpro.mobile

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
 override fun onCreate(savedInstanceState: Bundle?) { super.onCreate(savedInstanceState); setContent { MaterialTheme(colorScheme = darkColorScheme()) { var host by remember { mutableStateOf("http://192.168.1.100:11434") }; var model by remember { mutableStateOf("alex-pro") }; var text by remember { mutableStateOf("") }; Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { Text("ALEX PRO", style = MaterialTheme.typography.headlineMedium); Text("Android · подключение к Ollama на компьютере"); OutlinedTextField(host, { host = it }, label = { Text("Адрес компьютера") }); OutlinedTextField(model, { model = it }, label = { Text("Модель") }); OutlinedTextField(text, { text = it }, label = { Text("Сообщение") }); Button(onClick = { text = "Для отправки настройте сервер Ollama и его доступ по локальной сети." }) { Text("Отправить") }; Text(text) } } } }
}
