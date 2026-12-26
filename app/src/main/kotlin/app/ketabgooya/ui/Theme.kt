package app.ketabgooya.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import app.ketabgooya.R

private val Vazir = FontFamily(
  Font(R.font.vazirmatn_regular), Font(R.font.vazirmatn_medium, FontWeight.Medium), Font(R.font.vazirmatn_bold, FontWeight.Bold),
)

private val Light = lightColorScheme(
  primary = Color(0xFF0F4C5C), onPrimary = Color.White, primaryContainer = Color(0xFF0F4C5C), onPrimaryContainer = Color.White,
  secondary = Color(0xFFF4C168), onSecondary = Color(0xFF0F3A46), secondaryContainer = Color(0xFFFFE6B8), onSecondaryContainer = Color(0xFF3A2500),
  background = Color(0xFFFFFBF4), onBackground = Color(0xFF1D1B18), surface = Color(0xFFFFFBF4), onSurface = Color(0xFF1D1B18),
  surfaceContainer = Color(0xFFF7F0E4), surfaceContainerHigh = Color(0xFFF2EADC), surfaceContainerLow = Color(0xFFFBF5EA),
  onSurfaceVariant = Color(0xFF56514A), outlineVariant = Color(0xFFDCD3C4),
)
private val Dark = darkColorScheme(
  primary = Color(0xFF8FD0DF), onPrimary = Color(0xFF00363F), primaryContainer = Color(0xFF134E5C), onPrimaryContainer = Color(0xFFD3E8EC),
  secondary = Color(0xFFF2B84B), onSecondary = Color(0xFF3A2500), secondaryContainer = Color(0xFF5A3D00), onSecondaryContainer = Color(0xFFFFE6B8),
  background = Color(0xFF14140F), surface = Color(0xFF14140F), onSurface = Color(0xFFE8E2D8), onBackground = Color(0xFFE8E2D8),
  surfaceContainer = Color(0xFF201F1A), surfaceContainerHigh = Color(0xFF2B2924), surfaceContainerLow = Color(0xFF1B1A16),
  onSurfaceVariant = Color(0xFFC9C1B4), outlineVariant = Color(0xFF49453D),
)

@Composable
fun KetabTheme(content: @Composable () -> Unit) {
  fun TextStyle.fa() = copy(fontFamily = Vazir, textDirection = TextDirection.ContentOrRtl, lineHeight = fontSize * 1.6f, letterSpacing = androidx.compose.ui.unit.TextUnit.Unspecified)
  val t = Typography()
  MaterialTheme(
    colorScheme = if (isSystemInDarkTheme()) Dark else Light,
    typography = Typography(
      headlineSmall = t.headlineSmall.fa(), titleLarge = t.titleLarge.fa(), titleMedium = t.titleMedium.fa(), titleSmall = t.titleSmall.fa(),
      bodyLarge = t.bodyLarge.fa(), bodyMedium = t.bodyMedium.fa(), bodySmall = t.bodySmall.fa(),
      labelLarge = t.labelLarge.fa(), labelMedium = t.labelMedium.fa(), labelSmall = t.labelSmall.fa(),
    ),
    content = content,
  )
}
