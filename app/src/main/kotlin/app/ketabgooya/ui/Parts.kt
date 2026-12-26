package app.ketabgooya.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.ketabgooya.Covers

/** A plain cover. Its text is part of the picture: it follows the cover's size, not the phone's letter size. */
@Composable
fun Cover(title: String, modifier: Modifier = Modifier) {
  BoxWithConstraints(modifier.aspectRatio(0.72f).clip(RoundedCornerShape(8.dp)).background(Color(Covers.color(title))).clearAndSetSemantics {}) {
    val w = maxWidth
    Box(Modifier.align(Alignment.CenterStart).fillMaxHeight().width(w * 0.06f).background(Color.Black.copy(alpha = 0.22f)))
    val size = with(LocalDensity.current) { (w * if (title.length > 14) 0.115f else 0.15f).toSp() }
    Text(
      title, Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(start = w * 0.13f, end = w * 0.07f, bottom = w * 0.09f),
      color = Color.White, fontSize = size, lineHeight = size * 1.45f, fontWeight = FontWeight.Bold, textAlign = TextAlign.Right, maxLines = 4, overflow = TextOverflow.Ellipsis,
    )
  }
}

@Composable
fun Bar(value: Float, color: Color, track: Color = MaterialTheme.colorScheme.outlineVariant) {
  Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(track)) {
    Box(Modifier.fillMaxWidth(value.coerceIn(0f, 1f)).height(4.dp).background(color))
  }
}
