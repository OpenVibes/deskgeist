package com.openvibes.deskgeist.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalContentColor
import com.openvibes.deskgeist.R

/** Dark only. Ink ground, bone for what you press, green for what is alive, amber only for "needs you". Flat. */
object C {
    val ink = Color(0xFF0B0E0C)
    val s1 = Color(0xFF111512)
    val s2 = Color(0xFF181D19)
    val s3 = Color(0xFF212722)
    val line = Color(0xFF242B26)
    val line2 = Color(0xFF38413A)
    val text = Color(0xFFE8EBE5)
    val mut = Color(0xFF9DA69F)
    val faint = Color(0xFF78827A)
    val bone = Color(0xFFF1E9D6)
    val green = Color(0xFF7CE38B)
    val amber = Color(0xFFF0B849)
    val red = Color(0xFFF28B7A)
    val code = Color(0xFF080A09)
}

val Radius = RoundedCornerShape(7.dp)
val CardShape = RoundedCornerShape(12.dp)

val Display = FontFamily(Font(R.font.bricolage_bold, FontWeight.Bold))
val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
)
val Mono = FontFamily(Font(R.font.geist_mono, FontWeight.Normal))

object T {
    val body = TextStyle(fontFamily = Geist, fontSize = 16.sp, lineHeight = 25.sp, color = C.text)
    val small = TextStyle(fontFamily = Geist, fontSize = 14.sp, lineHeight = 20.sp, color = C.text)
    val meta = TextStyle(fontFamily = Geist, fontSize = 13.5.sp, lineHeight = 19.sp, color = C.mut)
    val caption = TextStyle(fontFamily = Geist, fontSize = 12.5.sp, lineHeight = 16.sp, color = C.faint)
    val label = TextStyle(fontFamily = Geist, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium, color = C.text)
    val strong = TextStyle(fontFamily = Geist, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, color = C.text)
    val mono = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 20.sp, color = C.text)
    val monoSmall = TextStyle(fontFamily = Mono, fontSize = 12.sp, lineHeight = 16.sp, color = C.faint)
    val title = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 24.sp, color = C.text)
    val h1 = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.6).sp, color = C.text)
    val h2 = TextStyle(fontFamily = Display, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 26.sp, color = C.text)
}

@Composable
fun DeskgeistTheme(content: @Composable () -> Unit) {
    val scheme = darkColorScheme(
        primary = C.bone, onPrimary = C.ink, secondary = C.green, onSecondary = C.ink,
        background = C.ink, onBackground = C.text, surface = C.s1, onSurface = C.text,
        surfaceVariant = C.s2, onSurfaceVariant = C.mut, surfaceTint = Color.Transparent,
        surfaceContainer = C.s1, surfaceContainerLow = C.s1, surfaceContainerHigh = C.s2, surfaceContainerHighest = C.s3, surfaceContainerLowest = C.ink,
        outline = C.line2, outlineVariant = C.line, error = C.red, onError = C.ink,
        scrim = Color(0xB8050706),
    )
    MaterialTheme(colorScheme = scheme, typography = Typography(bodyLarge = T.body, bodyMedium = T.small, bodySmall = T.meta)) {
        CompositionLocalProvider(LocalContentColor provides C.text, LocalTextStyle provides T.body, content = content)
    }
}

fun tintColor(hex: String?): Color = try { Color(android.graphics.Color.parseColor(hex ?: "#F1E9D6")) } catch (_: Exception) { C.bone }

@Composable
fun Label(text: String, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier, style: TextStyle = T.small, color: Color = Color.Unspecified, maxLines: Int = Int.MAX_VALUE, overflow: androidx.compose.ui.text.style.TextOverflow = androidx.compose.ui.text.style.TextOverflow.Clip) =
    Text(text, modifier, color = color, style = style, maxLines = maxLines, overflow = overflow)
