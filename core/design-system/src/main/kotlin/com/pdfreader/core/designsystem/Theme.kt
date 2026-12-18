package com.pdfreader.core.designsystem

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.pdfreader.core.common.model.ReaderTheme
import com.pdfreader.core.common.model.ThemeMode

private val LightColors = lightColorScheme(
    primary = Color(0xFF1F4E79),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD3E4F7),
    onPrimaryContainer = Color(0xFF0B2238),
    secondary = Color(0xFF3F6177),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD0E6F5),
    onSecondaryContainer = Color(0xFF10202C),
    tertiary = Color(0xFF7B5E2E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFF4E3C2),
    onTertiaryContainer = Color(0xFF2B1F05),
    background = Color(0xFFF7F9FC),
    onBackground = Color(0xFF15191D),
    surface = Color(0xFFF7F9FC),
    onSurface = Color(0xFF15191D),
    surfaceVariant = Color(0xFFE3E8EE),
    onSurfaceVariant = Color(0xFF454C55),
    outline = Color(0xFF757D87),
    error = Color(0xFFB3261E),
    onError = Color.White,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA6C8EE),
    onPrimary = Color(0xFF0A2A47),
    primaryContainer = Color(0xFF14395B),
    onPrimaryContainer = Color(0xFFD3E4F7),
    secondary = Color(0xFFA9C9DF),
    onSecondary = Color(0xFF0F2F40),
    secondaryContainer = Color(0xFF27485C),
    onSecondaryContainer = Color(0xFFD0E6F5),
    tertiary = Color(0xFFE1C58F),
    onTertiary = Color(0xFF3E2E0B),
    tertiaryContainer = Color(0xFF5A4418),
    onTertiaryContainer = Color(0xFFF4E3C2),
    background = Color(0xFF101418),
    onBackground = Color(0xFFE1E5EA),
    surface = Color(0xFF101418),
    onSurface = Color(0xFFE1E5EA),
    surfaceVariant = Color(0xFF3F464E),
    onSurfaceVariant = Color(0xFFC2C9D1),
    outline = Color(0xFF8C949D),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
)

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontSize = 21.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Medium),
)

@Composable
fun PdfReaderTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    MaterialTheme(
        colorScheme = if (dark) DarkColors else LightColors,
        typography = AppTypography,
        content = content,
    )
}

/** Whether the dark colour scheme should be used for a [ThemeMode]. */
@Composable
fun ThemeMode.isDark(): Boolean = when (this) {
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
    ThemeMode.LIGHT -> false
    ThemeMode.DARK -> true
}

/** Resolves [ReaderTheme.AUTO] against the active app background. */
@Composable
fun ReaderTheme.resolve(darkAppTheme: Boolean): ReaderTheme = when (this) {
    ReaderTheme.AUTO -> if (darkAppTheme) ReaderTheme.NIGHT else ReaderTheme.NORMAL
    else -> this
}

val ReaderBackgroundNormal = Color(0xFFE7E9EE)
val ReaderBackgroundSepia = Color(0xFFEADFC8)
val ReaderBackgroundNight = Color(0xFF0B0C0E)
