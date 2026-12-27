package app.ketabgooya.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ketabgooya.R

/** How the app works, told by itself: res/raw/story.txt, where `# ` starts a heading and `> ` a highlighted line. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StoryScreen(onBack: () -> Unit) {
  val context = LocalContext.current
  val parts = remember { context.resources.openRawResource(R.raw.story).bufferedReader().use { it.readText() }.lines().filter { it.isNotBlank() } }
  BackHandler(onBack = onBack)
  Scaffold(
    topBar = {
      TopAppBar({ Text("داستان کتاب گویا", fontWeight = FontWeight.Bold) }, navigationIcon = { IconButton(onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "بازگشت") } })
    },
  ) { padding ->
    LazyColumn(Modifier.padding(padding), contentPadding = PaddingValues(24.dp, 0.dp, 24.dp, 48.dp)) {
      items(parts) { p ->
        when {
          p.startsWith("# ") -> Text(p.drop(2), Modifier.padding(top = 28.dp, bottom = 8.dp), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
          p.startsWith("> ") -> Surface(Modifier.fillMaxWidth().padding(vertical = 12.dp), shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
            Text(p.drop(2), Modifier.padding(20.dp), fontWeight = FontWeight.Medium, lineHeight = 30.sp)
          }
          else -> Text(p, Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodyLarge, lineHeight = 30.sp)
        }
      }
    }
  }
}
