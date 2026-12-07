package io.github.wifidating.app

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Palette {
    val Bg = Color(0xFF120B1E)        // Nachtpflaume
    val Surface = Color(0xFF1D1330)
    val SurfaceHi = Color(0xFF2A1D45)
    val Accent = Color(0xFFFF6B8A)    // Signal-Koralle
    val TextMain = Color(0xFFF6F1FB)
    val TextDim = Color(0xFFB9A9D6)
}

// Alle Schriften mindestens 22 sp, sie wachsen mit der Systemschrift mit.
private val Body = TextStyle(fontSize = 22.sp, lineHeight = 30.sp)
private val Label = TextStyle(fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold)

val AppTypography = Typography(
    displayMedium = TextStyle(fontSize = 44.sp, lineHeight = 50.sp, fontWeight = FontWeight.ExtraBold),
    titleLarge = TextStyle(fontSize = 30.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold),
    titleMedium = Label,
    titleSmall = Label,
    bodyLarge = Body,
    bodyMedium = Body,
    bodySmall = Body,
    labelLarge = Label,
    labelMedium = Label,
    labelSmall = Label
)

@Composable
fun WiFiDatingTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Palette.Accent,
            onPrimary = Palette.Bg,
            secondary = Palette.Accent,
            onSecondary = Palette.Bg,
            background = Palette.Bg,
            onBackground = Palette.TextMain,
            surface = Palette.Surface,
            onSurface = Palette.TextMain,
            surfaceVariant = Palette.SurfaceHi,
            onSurfaceVariant = Palette.TextDim,
            outline = Palette.TextDim
        ),
        typography = AppTypography,
        content = content
    )
}
