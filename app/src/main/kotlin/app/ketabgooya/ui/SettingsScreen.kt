package app.ketabgooya.ui

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.ketabgooya.Power

private val CREDITS = listOf(
  "صدا: pocket-tts-farsi-v2، CC BY-NC 4.0 (غیرتجاری)" to "https://huggingface.co/mehdi-hf/pocket-tts-farsi-v2",
  "تلفظ: Homo-GE2PE، MIT" to "https://huggingface.co/mehdi-hf/Homo-GE2PE-Persian-HF",
  "خواندن صفحه‌ها: ketab-ocr، Apache 2.0" to "https://github.com/iw4p/ketab-ocr",
  "نسخه‌ی اندروید ketab-ocr: MIT" to "https://github.com/saeid-h/ketab-ocr-apps",
  "قلم وزیرمتن: OFL 1.1" to "https://github.com/rastikerdar/vazirmatn",
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onCorrections: () -> Unit, onBack: () -> Unit) {
  val context = LocalContext.current
  var story by rememberSaveable { mutableStateOf(false) }
  if (story) return StoryScreen { story = false }
  Scaffold(
    topBar = {
      TopAppBar({ Text("تنظیمات", fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } })
    },
  ) { padding ->
    Column(Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp)) {
      Row(
        Modifier.fillMaxWidth().toggleable(Power.onlyPlugged, role = Role.Switch) { Power.change(context.applicationContext, it) }.padding(vertical = 8.dp),
        Arrangement.spacedBy(16.dp), Alignment.CenterVertically,
      ) {
        Column(Modifier.weight(1f)) {
          Text("ساختن کتاب فقط هنگام شارژ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
          Text("کتاب‌ها منتظر می‌مانند تا گوشی را به شارژ بزنید، تا باتری خالی نشود.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(Power.onlyPlugged, null)
      }
      Spacer(Modifier.height(16.dp))
      Text("تلفظ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      Text("اگر اسمی اشتباه خوانده می‌شود، این‌جا درستش کنید.", color = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(Modifier.height(8.dp))
      OutlinedButton(onCorrections) { Text("اصلاح تلفظ کلمه‌ها") }
      Spacer(Modifier.height(24.dp))
      Text("درباره‌ی برنامه", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      Text("ساخته‌ی فردین عبدی (Fardin Abdi)", color = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(Modifier.height(8.dp))
      Button({ story = true }) { Text("داستان کتاب گویا: من چطور کتاب می‌خوانم؟") }
      OutlinedButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "https://www.linkedin.com/in/fardinabdi".toUri())) } }) { Text("فردین عبدی در لینکدین") }
      Spacer(Modifier.height(24.dp))
      Text("با سپاس از", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      for ((text, url) in CREDITS) TextButton({ runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri())) } }) {
        Text(text, Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall)
      }
    }
  }
}
