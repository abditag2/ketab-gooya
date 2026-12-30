package app.ketabgooya.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ketabgooya.Book
import app.ketabgooya.Improve
import app.ketabgooya.Maker
import app.ketabgooya.RareWord
import app.ketabgooya.Stage
import app.ketabgooya.book.RareWords
import app.ketabgooya.book.SpeechText.persianDigits
import app.ketabgooya.player
import app.ketabgooya.voice.Reader
import app.ketabgooya.voice.Readings
import app.ketabgooya.voice.Saying
import app.ketabgooya.voice.Voice
import app.ketabgooya.words
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** The line in a book's page that leads to the questions. Quiet: it can be sent away for this book, and nothing waits for it. */
@Composable
fun AskCard(book: Book, onOpen: () -> Unit) {
  val context = LocalContext.current
  val words by context.words.of(book.id).collectAsState()
  if (!book.working || !context.words.ask || words.questions.isEmpty()) return
  Surface(onOpen, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
    Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
      Column(Modifier.weight(1f).padding(vertical = 12.dp)) {
        Text("«${words.questions[0].word}» را چطور بخوانم؟", fontWeight = FontWeight.Bold)
        Text("اگر دوست داشتید، کمکم کنید.", style = MaterialTheme.typography.bodySmall)
      }
      IconButton({ context.words.hide(book.id); Improve.plan(context) }) { Icon(Icons.Default.Close, "برای این کتاب نپرس", Modifier.size(20.dp)) }
    }
  }
}

/** Asks about one word after another; every answer counts by itself, and the reader leaves when they like. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskScreen(book: Book, onBack: () -> Unit) {
  val context = LocalContext.current
  val words by context.words.of(book.id).collectAsState()
  val question = words.questions.firstOrNull()
  val asksToSend = Improve.asks(context, words.words.count { it.answer != null })
  val leave = { if (asksToSend) Improve.decide(context, false); onBack() }  // it is asked once: who walks away has said no
  BackHandler(onBack = leave)
  DisposableEffect(Unit) { onDispose { Improve.plan(context) } }
  Scaffold(
    Modifier.imePadding(),
    topBar = {
      TopAppBar({ Text("این را چطور بخوانم؟", fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(leave) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } })
    },
  ) { padding ->
    Column(
      Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
      Arrangement.spacedBy(12.dp), Alignment.CenterHorizontally,
    ) {
      when {
        asksToSend -> ConsentQuestion { Improve.decide(context, it) }
        question != null -> Question(book, question)
        else -> Answers(book, onBack)
      }
    }
  }
}

/** From where on an answer is heard. */
private fun holds(book: Book) =
  if (book.stage == Stage.DONE) "این کتاب ساخته شده. برای شنیدن تغییرها، از گزینه‌های کتاب «ساختن دوباره» را بزنید."
  else if (book.ready.isEmpty()) "جوابتان فقط برای همین کتاب است."
  else "جوابتان برای همین کتاب است، از فصل ${persianDigits(book.ready.size + 1)} به بعد. فصل‌های آماده عوض نمی‌شوند."

@Composable
private fun Question(book: Book, w: RareWord) {
  val context = LocalContext.current
  val quiet = MaterialTheme.colorScheme.onSurfaceVariant
  var own by remember(w.word) { mutableStateOf(false) }
  Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.surfaceContainerHigh) {
    Text(
      buildAnnotatedString {
        val at = RareWords.place(w.sentence, w.word) ?: IntRange.EMPTY
        append(w.sentence)
        addStyle(SpanStyle(MaterialTheme.colorScheme.primary, 22.sp, FontWeight.Bold), if (at.isEmpty()) 0 else at.first, if (at.isEmpty()) 0 else at.last + 1)
      },
      Modifier.padding(16.dp), style = MaterialTheme.typography.bodyLarge, lineHeight = 32.sp,
    )
  }
  if (own) Own(w, onBack = { own = false }) { say, text -> context.words.answer(book.id, w.word, say, text) }
  else {
    for (r in w.readings) Choice(Readings.shown(w.word, r.signs), Saying(w.word, r.signs)) { context.words.answer(book.id, w.word, Saying(w.word, r.signs)) }
    OutlinedButton({ own = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("هیچ‌کدام؛ خودم می‌نویسم") }
  }
  TextButton({ context.words.skip(book.id, w.word) }, Modifier.heightIn(min = 48.dp)) { Text("نمی‌دانم") }
  Text(holds(book), style = MaterialTheme.typography.bodySmall, color = quiet, textAlign = TextAlign.Center)
}

/** The word to be written with its vowels, or as it is heard. The signs have buttons of their own: many people never find them on the keyboard. */
@Composable
private fun Own(w: RareWord, onBack: () -> Unit, onSay: (Saying, String) -> Unit) {
  var text by remember { mutableStateOf(TextFieldValue(w.word, TextRange(1))) }
  val say = Readings.written(w.word, text.text, w.readings)
  val focus = remember { FocusRequester() }
  LaunchedEffect(Unit) { focus.requestFocus() }
  OutlinedTextField(
    text, { if (it.text.length <= 60) text = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text("چطور خوانده می‌شود؟") }, singleLine = true,
    textStyle = MaterialTheme.typography.headlineSmall.copy(fontSize = 30.sp),
  )
  Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    for ((sign, name) in listOf('\u064e' to "زبر", '\u0650' to "زیر", '\u064f' to "پیش", '\u0651' to "تشدید")) {
      OutlinedButton({
        val at = text.selection.end
        if (at > 0) text = TextFieldValue(text.text.substring(0, at) + sign + text.text.substring(at), TextRange(at + 1))
      }, Modifier.weight(1f).heightIn(min = 48.dp), contentPadding = PaddingValues(2.dp)) { Text("ـ$sign $name", maxLines = 1) }
    }
  }
  Text("بعد از هر حرف، صدایش را بزنید، مثل «شُهره»؛ یا کلمه را همان‌طور که شنیده می‌شود بنویسید، مثل «خاهَر» برای «خواهر».", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  Button({ say?.let { onSay(it, text.text.trim()) } }, Modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = say != null) { Text("همین‌طور بخوان") }
  TextButton(onBack, Modifier.heightIn(min = 48.dp)) { Text("برگشت به پیشنهادها") }
}

/** One way to say the word: a touch chooses it, the small button says it. */
@Composable
private fun Choice(shown: String, say: Saying, onChoose: () -> Unit) {
  Surface(onChoose, Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.primaryContainer) {
    Row(Modifier.heightIn(min = 64.dp).padding(start = 20.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
      Text(shown, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontSize = 30.sp, lineHeight = 48.sp)
      SayButton(shown, say)
    }
  }
}

/** Says a word with the voice that is making a book just now. When none is, there is no button: loading one takes long and much memory. */
@Composable
private fun SayButton(shown: String, say: Saying) {
  val voice = Maker.speaker ?: return
  val signs = say.signs?.takeIf { Readings.OPEN !in it } ?: return
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var busy by remember { mutableStateOf(false) }
  IconButton({
    context.player.exo.pause()
    scope.launch {
      busy = true
      try {
        val sound = withContext(Dispatchers.Default) { voice.word(Reader.said(say.text.toList(), signs)) }
        if (sound.isNotEmpty()) play(sound)
      } catch (e: ai.onnxruntime.OrtException) {
        android.util.Log.w("KetabGooya", "a word", e)
      } finally {
        busy = false
      }
    }
  }, Modifier.size(56.dp), enabled = !busy) {
    if (busy) CircularProgressIndicator(Modifier.size(24.dp), color = MaterialTheme.colorScheme.onPrimaryContainer, strokeWidth = 2.dp)
    else Icon(Icons.AutoMirrored.Filled.VolumeUp, "شنیدن $shown")
  }
}

private suspend fun play(sound: FloatArray) = withContext(Dispatchers.IO) {
  val track = AudioTrack.Builder()
    .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
    .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(Voice.SAMPLE_RATE).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(sound.size * 4).build()
  try {
    track.write(sound, 0, sound.size, AudioTrack.WRITE_BLOCKING)
    track.play()
    kotlinx.coroutines.delay(sound.size * 1000L / Voice.SAMPLE_RATE + 200)
  } finally {
    track.release()
  }
}

/** When nothing is left to ask: what was answered, to be taken back or changed. */
@Composable
private fun Answers(book: Book, onBack: () -> Unit) {
  val context = LocalContext.current
  val words by context.words.of(book.id).collectAsState()
  val answered = words.asked.filter { it.answer != null || it.skipped }
  Text(if (answered.any { it.answer != null }) "ممنون! این‌ها را یاد گرفتم." else "فعلاً سؤالی ندارم.", Modifier.fillMaxWidth(), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
  for (w in answered) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
    Text(w.answer?.let { it.signs?.let { s -> Readings.shown(it.text, s) } ?: it.text } ?: "${w.word}؟", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
    TextButton({ context.words.ask(book.id, w.word) }) { Text(if (w.answer != null) "تغییر" else "جواب می‌دهم") }
  }
  Text(holds(book), Modifier.fillMaxWidth(), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
  Button(onBack, Modifier.fillMaxWidth().heightIn(min = 56.dp)) { Text("برگشت به کتاب") }
}
