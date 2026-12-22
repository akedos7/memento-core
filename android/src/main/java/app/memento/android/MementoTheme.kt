package app.memento.android

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Ortak koyu zemin ve lavanta. Uygulama kendi vurgu rengini seçer, zemin ve metin renkleri buradan gelir. */
object MementoColors {
    val bg = Color(0xFF08090D)
    val surface = Color(0xFF12131B)
    val surface2 = Color(0xFF1B1C28)
    val line = Color(0xFF2A2B3D)
    val text = Color(0xFFE9E8F5)
    val muted = Color(0xFF8F8EA9)
    val lavender = Color(0xFF8F86FF)
    val lavenderStrong = Color(0xFF6A5CF2)
    val good = Color(0xFF5FD4A0)
    val warn = Color(0xFFF6C177)
    val bad = Color(0xFFEF7D8C)
}

@Composable
fun MementoTheme(accent: Color = MementoColors.lavender, secondary: Color = MementoColors.lavender, content: @Composable () -> Unit) {
    val c = MementoColors
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = accent,
            onPrimary = c.bg,
            primaryContainer = c.surface2,
            onPrimaryContainer = c.text,
            secondary = secondary,
            onSecondary = c.bg,
            secondaryContainer = c.surface2,
            onSecondaryContainer = c.text,
            background = c.bg,
            onBackground = c.text,
            surface = c.surface,
            onSurface = c.text,
            surfaceVariant = c.surface2,
            onSurfaceVariant = c.muted,
            surfaceContainer = c.surface,
            surfaceContainerHigh = c.surface2,
            surfaceContainerHighest = c.surface2,
            outline = c.line,
            outlineVariant = c.line,
            error = c.bad,
        ),
        content = content,
    )
}
