package com.aistudio.pantrycards.fixture.ui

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
import androidx.compose.ui.unit.sp
import com.aistudio.pantrycards.fixture.R

val PantrySans = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold),
)

val PantryMono = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
)

private val PantryLightScheme = lightColorScheme(
    primary = Color(0xFF436556),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD6E4DC),
    onPrimaryContainer = Color(0xFF173126),
    secondary = Color(0xFF4E5E6C),
    secondaryContainer = Color(0xFFDCE3EA),
    background = Color(0xFFF5F1E8),
    surface = Color(0xFFFAF8F3),
    surfaceContainerLow = Color(0xFFF0EAE0),
    error = Color(0xFF9E3B3B),
    errorContainer = Color(0xFFF6DADA),
    onErrorContainer = Color(0xFF4C1212),
)

private val PantryDarkScheme = darkColorScheme(
    primary = Color(0xFF94B8A8),
    onPrimary = Color(0xFF132B21),
    primaryContainer = Color(0xFF2A4237),
    onPrimaryContainer = Color(0xFFD5E8DF),
    secondary = Color(0xFFA7B8C8),
    secondaryContainer = Color(0xFF313F4B),
    background = Color(0xFF16191B),
    surface = Color(0xFF1D2124),
    surfaceContainerLow = Color(0xFF23282C),
    error = Color(0xFFE38C8C),
    errorContainer = Color(0xFF5A2424),
    onErrorContainer = Color(0xFFFADADA),
)

private val PantryTypography = Typography(
    titleLarge = TextStyle(fontFamily = PantrySans, fontWeight = FontWeight.SemiBold, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = PantrySans, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = PantrySans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontFamily = PantrySans, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontFamily = PantrySans, fontWeight = FontWeight.Normal, fontSize = 12.sp, lineHeight = 16.sp),
    labelMedium = TextStyle(fontFamily = PantrySans, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, lineHeight = 16.sp),
)

@Composable
fun PantryCardsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) PantryDarkScheme else PantryLightScheme,
        typography = PantryTypography,
        content = content,
    )
}
