package io.betterstremio.tv.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

object Palette {
    val background = Color(0xFF0E0C14)
    val surface = Color(0xFF1C1A24)
    val surfaceHigh = Color(0xFF2A2734)
    val accent = Color(0xFF7B5BF5)
    val accentSoft = Color(0xFF9F87FF)
    val text = Color(0xFFF4F3F8)
    val textDim = Color(0xFFB3B0C2)
    val textFaint = Color(0xFF7D7A8C)
    val focusBorder = Color(0xFFFFFFFF)
    val success = Color(0xFF22B365)
}

object Type {
    val heroTitle = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold, color = Palette.text)
    val rowTitle = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = Palette.text)
    val body = TextStyle(fontSize = 13.sp, color = Palette.text, lineHeight = 19.sp)
    val meta = TextStyle(fontSize = 12.sp, color = Palette.textDim)
    val label = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Palette.text)
    val small = TextStyle(fontSize = 11.sp, color = Palette.textDim)
}

@Composable
fun BetterStremioTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.accent,
            onPrimary = Color.White,
            background = Palette.background,
            onBackground = Palette.text,
            surface = Palette.surface,
            onSurface = Palette.text,
            surfaceVariant = Palette.surfaceHigh,
            onSurfaceVariant = Palette.textDim,
            inverseSurface = Color.White,
            inverseOnSurface = Color.Black,
            border = Palette.focusBorder,
        ),
        content = content,
    )
}
