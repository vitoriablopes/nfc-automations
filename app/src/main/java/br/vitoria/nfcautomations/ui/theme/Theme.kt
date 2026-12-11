package br.vitoria.nfcautomations.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.vitoria.nfcautomations.core.settings.ThemeMode
import br.vitoria.nfcautomations.core.settings.UserSettings

private fun Color.mix(other: Color, f: Float) = Color(
    red = red + (other.red - red) * f, green = green + (other.green - green) * f, blue = blue + (other.blue - blue) * f, alpha = 1f,
)

private fun lightScheme(accent: Color) = lightColorScheme(
    primary = accent,
    onPrimary = Color.White,
    primaryContainer = accent.mix(Color.White, 0.82f),
    onPrimaryContainer = accent.mix(Color.Black, 0.55f),
    secondary = Color(0xFF52606D),
    secondaryContainer = Color(0xFFE4E8EE),
    onSecondaryContainer = Color(0xFF1F2933),
    tertiary = Color(0xFF0F9D7A),
    tertiaryContainer = Color(0xFFD5F3EA),
    background = Color(0xFFF7F8FA),
    surface = Color(0xFFF7F8FA),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF2F4F7),
    surfaceContainer = Color(0xFFECEFF3),
    surfaceContainerHigh = Color(0xFFE6E9EE),
    surfaceVariant = Color(0xFFE6E9EE),
    outline = Color(0xFFB8C0CC),
    outlineVariant = Color(0xFFD9DEE5),
    error = Color(0xFFC62828),
    errorContainer = Color(0xFFFCE4E4),
)

private fun darkScheme(accent: Color) = darkColorScheme(
    primary = accent.mix(Color.White, 0.35f),
    onPrimary = accent.mix(Color.Black, 0.7f),
    primaryContainer = accent.mix(Color.Black, 0.55f),
    onPrimaryContainer = accent.mix(Color.White, 0.8f),
    secondary = Color(0xFFB8C2CF),
    secondaryContainer = Color(0xFF2A313B),
    onSecondaryContainer = Color(0xFFDDE3EA),
    tertiary = Color(0xFF5FD3B0),
    tertiaryContainer = Color(0xFF173F35),
    background = Color(0xFF0F1216),
    surface = Color(0xFF0F1216),
    surfaceContainerLowest = Color(0xFF0B0D10),
    surfaceContainerLow = Color(0xFF15191E),
    surfaceContainer = Color(0xFF1A1F25),
    surfaceContainerHigh = Color(0xFF20262D),
    surfaceVariant = Color(0xFF242A32),
    outline = Color(0xFF4A5360),
    outlineVariant = Color(0xFF2E353F),
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF4A1E1E),
)

private val AppTypography = Typography().let { t ->
    t.copy(
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold, fontSize = 22.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium),
        bodySmall = t.bodySmall.copy(lineHeight = 17.sp),
    )
}

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun NfcAutomationsTheme(settings: UserSettings, content: @Composable () -> Unit) {
    val dark = when (settings.theme) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
    }
    val accent = Color(settings.accent)
    val ctx = LocalContext.current
    val scheme = when {
        settings.dynamicColor && Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        dark -> darkScheme(accent)
        else -> lightScheme(accent)
    }
    MaterialTheme(colorScheme = scheme, typography = AppTypography, shapes = AppShapes, content = content)
}

val MonoStyle = TextStyle(fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontSize = 12.sp, lineHeight = 16.sp)

val AccentChoices = listOf(
    0xFF3B6FE0, 0xFF6366F1, 0xFF8B5CF6, 0xFFDB2777, 0xFFE11D48, 0xFFF97316,
    0xFFEAB308, 0xFF16A34A, 0xFF0F9D7A, 0xFF0891B2, 0xFF64748B, 0xFF1F2937,
)
