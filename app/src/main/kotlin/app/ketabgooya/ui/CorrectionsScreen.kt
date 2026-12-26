package app.ketabgooya.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.ketabgooya.Library

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CorrectionsScreen(library: Library, onBack: () -> Unit) {
  val corrections by library.corrections.collectAsState()
  var word by remember { mutableStateOf("") }
  var say by remember { mutableStateOf("") }
  Scaffold(
    Modifier.imePadding(),
    topBar = {
      TopAppBar({ Text("اصلاح تلفظ", fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } })
    },
  ) { padding ->
    LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
      item {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
          Text(
            "اگر کلمه‌ای، مثلاً یک اسم، اشتباه خوانده می‌شود، بنویسید چطور گفته شود. صداهایی که از این به بعد ساخته می‌شوند اصلاح می‌شوند.",
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(word, { word = it }, Modifier.fillMaxWidth(), label = { Text("کلمه در کتاب") }, singleLine = true)
          OutlinedTextField(say, { say = it }, Modifier.fillMaxWidth(), label = { Text("چطور خوانده شود") }, singleLine = true)
          Button({ library.correct(word, say); word = ""; say = "" }, enabled = word.isNotBlank() && say.isNotBlank()) { Text("افزودن") }
        }
      }
      items(corrections.entries.toList(), key = { it.key }) { (from, to) ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
          Column(Modifier.weight(1f)) {
            Text(from, fontWeight = FontWeight.Medium)
            Text(to, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          IconButton({ library.correct(from, null) }) { Icon(Icons.Outlined.Delete, "حذف $from") }
        }
      }
    }
  }
}
