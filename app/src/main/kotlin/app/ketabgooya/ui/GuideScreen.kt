package app.ketabgooya.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.HourglassTop
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.ketabgooya.R

/** What the app does and how to use it. Comes by itself the first times the app is opened, and with the help button. */
@Composable
fun GuideScreen(onClose: () -> Unit) {
  Scaffold(
    bottomBar = {
      Box(Modifier.fillMaxWidth().navigationBarsPadding().padding(24.dp, 8.dp, 24.dp, 16.dp), Alignment.Center) {
        Button(onClose, Modifier.widthIn(max = 420.dp).fillMaxWidth(), contentPadding = PaddingValues(32.dp, 14.dp)) { Text("فهمیدم، برویم", style = MaterialTheme.typography.titleMedium) }
      }
    },
  ) { padding ->
    Column(Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), Arrangement.Center, Alignment.CenterHorizontally) {
      Icon(painterResource(R.drawable.ic_book_wave), null, Modifier.size(104.dp), tint = MaterialTheme.colorScheme.primary)
      Text("به کتاب گویا خوش آمدید", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
      Spacer(Modifier.height(8.dp))
      Text("این برنامه کتاب‌های فارسی شما را با صدای بلند می‌خواند.", textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Spacer(Modifier.height(28.dp))
      Steps()
      Spacer(Modifier.height(20.dp))
      Step(Icons.Outlined.Lock, "فقط روی گوشی خودتان", "نه ثبت‌نام می‌خواهد و نه اینترنت؛ فقط گرفتن کتاب‌های نمونه اینترنت لازم دارد. بی‌اجازه‌ی شما هیچ چیز از گوشی بیرون نمی‌رود.")
    }
  }
}

@Composable
fun Steps() = Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
  Step(Icons.Outlined.FileOpen, "۱. کتاب را انتخاب کنید", "یک فایل PDF، EPUB یا متنی که در گوشی دارید، یا یکی از کتاب‌های نمونه.")
  Step(Icons.Outlined.HourglassTop, "۲. کمی صبر کنید", "ساختن صدا چند ساعت طول می‌کشد. شب گوشی را به شارژ بزنید و برنامه را نبندید؛ فصل اول زودتر از بقیه آماده می‌شود.")
  Step(Icons.Outlined.Headphones, "۳. گوش کنید", "هر وقت برگردید، از همان‌جا که بودید ادامه می‌دهد.")
}

@Composable
private fun Step(icon: ImageVector, title: String, text: String) {
  Row(Modifier.widthIn(max = 420.dp).fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
    Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), Alignment.Center) {
      Icon(icon, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
    }
    Column(Modifier.weight(1f)) {
      Text(title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
      Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
  }
}
