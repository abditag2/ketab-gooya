package app.ketabgooya.ui

import android.icu.text.SimpleDateFormat
import android.icu.util.Calendar
import android.icu.util.ULocale
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import app.ketabgooya.outbox
import org.json.JSONObject
import java.util.Date

/** What is said before somebody lets the app send words, here and in the settings. */
@Composable
private fun WhatIsSent() {
  Text("اگر اجازه بدهید، کلمه‌هایی که درباره‌شان پرسیده‌ام فرستاده می‌شود تا خواننده‌ی بعدی برنامه از آن‌ها یاد بگیرد.")
  Text("فرستاده می‌شود: آن کلمه، یک جمله‌ی کتاب که کلمه در آن است، تلفظ‌های پیشنهادی و جواب شما (یا این‌که جوابی ندادید)، و شماره‌ی نسخه‌ی برنامه.")
  Text("فرستاده نمی‌شود: نام کتاب و نویسنده، هیچ نشانی از شما یا گوشی‌تان، و هیچ متن دیگری از کتاب.")
}

/** Asked once, after a few answers. */
@Composable
fun ConsentQuestion(onDecide: (Boolean) -> Unit) {
  Text("کمک می‌کنید من بهتر بخوانم؟", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
  WhatIsSent()
  Text("هر وقت خواستید، در تنظیمات می‌بینید چه چیزی رفته و خاموشش می‌کنید.", color = MaterialTheme.colorScheme.onSurfaceVariant)
  Button({ onDecide(false) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("نه، چیزی نفرست") }
  OutlinedButton({ onDecide(true) }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("بله، بفرست") }
}

/** Everything that waits to be sent and everything that was, just as it goes. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImproveScreen(onBack: () -> Unit) {
  val context = LocalContext.current
  val outbox = context.outbox
  val content by outbox.content.collectAsState()
  BackHandler(onBack = onBack)
  Scaffold(
    topBar = {
      TopAppBar({ Text("چه چیزی فرستاده می‌شود؟", fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } })
    },
  ) { padding ->
    LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(24.dp, 8.dp, 24.dp, 48.dp)) {
      item { WhatIsSent() }
      item { Quiet("روی هرکدام بزنید تا عین چیزی را که می‌رود ببینید.") }
      item { Heading("در انتظار فرستادن") }
      if (content.waiting.isEmpty()) item { Quiet("چیزی منتظر نیست.") } else item {
        Quiet("وقتی گوشی به شارژ و وای‌فای وصل باشد، کم‌کم می‌روند. هرکدام را نخواستید پاک کنید.")
        TextButton(outbox::removeAll) { Text("پاک کردن همه") }
      }
      items(content.waiting) { Item(it) { IconButton({ outbox.remove(it) }) { Icon(Icons.Outlined.Delete, "پاک کردن") } } }
      item { Heading("فرستاده شده") }
      if (content.sent.isEmpty()) item { Quiet("هنوز چیزی فرستاده نشده.") }
      items(content.sent.asReversed()) { Item(it.text) { Quiet(date(it.at)) } }
    }
  }
}

private fun date(at: Long): String = ULocale("fa_IR@calendar=persian").let { SimpleDateFormat("d MMMM", it).apply { calendar = Calendar.getInstance(it) }.format(Date(at)) }

@Composable
private fun Heading(text: String) = Text(text, Modifier.padding(top = 24.dp, bottom = 4.dp), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)

@Composable
private fun Quiet(text: String) = Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)

/** In words, and after a touch letter by letter as it goes. */
@Composable
private fun Item(text: String, end: @Composable () -> Unit) {
  var exact by remember(text) { mutableStateOf(false) }
  val o = remember(text) { JSONObject(text) }
  Row(Modifier.fillMaxWidth().clickable { exact = !exact }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
      val answer = o.optJSONObject("written") ?: if (o.isNull("choice")) null else o.getJSONArray("readings").getJSONObject(o.getInt("choice"))
      Text("${o.getString("word")}: ${answer?.getString("text") ?: "بی‌جواب"}", fontWeight = FontWeight.Bold)
      Text(o.getString("sentence"), style = MaterialTheme.typography.bodyMedium)
      if (exact) Text(text, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Ltr, textAlign = TextAlign.Left), color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    end()
  }
  HorizontalDivider()
}
