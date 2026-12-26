package app.ketabgooya.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.ketabgooya.AudioFile
import app.ketabgooya.Models
import app.ketabgooya.Player
import app.ketabgooya.voice.Voice
import app.ketabgooya.voice.VoiceId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val SAMPLE = "شبِ سردِ زمستان بود و صدای باد در کوچه‌های باریک می‌پیچید. مادر چراغ را روشن کرد و کنار پنجره نشست."

@Composable
fun VoicePicker(player: Player, chosen: VoiceId, onChoose: (VoiceId) -> Unit) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var making by remember { mutableStateOf<VoiceId?>(null) }
  DisposableEffect(Unit) { onDispose { player.endSample() } }
  for (v in VoiceId.entries.filter { Models.has(context, it) }) {
    Row(
      Modifier.fillMaxWidth().selectable(chosen == v, role = Role.RadioButton) { onChoose(v) }.padding(vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      RadioButton(chosen == v, null, Modifier.padding(12.dp))
      Column(Modifier.weight(1f)) {
        Text(v.title, fontWeight = FontWeight.Medium)
        Text(v.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
      if (making == v) CircularProgressIndicator(Modifier.padding(12.dp).size(24.dp), strokeWidth = 2.dp)
      else IconButton({
        making = v
        scope.launch {
          val file = File(context.cacheDir, "sample-${v.name}.m4a")
          runCatching {
            if (!file.exists()) withContext(Dispatchers.Default) {
              Models.voice(context, v).use { voice -> AudioFile(file, Voice.SAMPLE_RATE).use { out -> out.write(voice.speak(SAMPLE)); out.finish() } }
            }
            player.sample(file)
          }.onFailure { android.util.Log.e("KetabGooya", "sample", it) }
          making = null
        }
      }, enabled = making == null) { Icon(Icons.Default.PlayArrow, "نمونه‌ی صدای ${v.title}") }
    }
  }
}
