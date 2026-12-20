package com.smartdosing.app.ui.theme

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
import com.smartdosing.app.data.model.ThemePreference

object IndustrialColors {
    val NavyPrimary = Color(0xFF0F2D52)
    val NavyPrimaryDark = Color(0xFF8BB8F0)
    val SlateSecondary = Color(0xFF1E4D7B)
    val TealAccent = Color(0xFF0F8A5F)

    val StatusNormal = Color(0xFF0F8A5F)
    val StatusNormalBg = Color(0xFFE6F5EF)
    val StatusWarning = Color(0xFFD97706)
    val StatusWarningBg = Color(0xFFFEF3C7)
    val StatusError = Color(0xFFC62828)
    val StatusErrorBg = Color(0xFFFEE2E2)
    val StatusDisconnected = Color(0xFF64748B)
    val StatusDisconnectedBg = Color(0xFFE2E8F0)

    val SimulationBannerBg = Color(0xFF1E3A5F)
    val SimulationBannerFg = Color(0xFFE0F2FE)

    val LightCanvas = Color(0xFFF4F6F9)
    val LightCard = Color(0xFFFFFFFF)
    val LightBorder = Color(0xFFD9E2EC)

    val DarkCanvas = Color(0xFF0E1726)
    val DarkCard = Color(0xFF162235)
    val DarkBorder = Color(0xFF283852)

    val WaterFillTop = Color(0xFF38BDF8)
    val WaterFillBottom = Color(0xFF0284C7)
}

private val LightColors = lightColorScheme(
    primary = IndustrialColors.NavyPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD8E6F8),
    onPrimaryContainer = IndustrialColors.NavyPrimary,
    secondary = IndustrialColors.SlateSecondary,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE2ECF7),
    onSecondaryContainer = IndustrialColors.NavyPrimary,
    tertiary = IndustrialColors.TealAccent,
    onTertiary = Color.White,
    background = IndustrialColors.LightCanvas,
    onBackground = Color(0xFF0F172A),
    surface = IndustrialColors.LightCard,
    onSurface = Color(0xFF0F172A),
    surfaceVariant = Color(0xFFEFF3F8),
    onSurfaceVariant = Color(0xFF475569),
    outline = IndustrialColors.LightBorder,
    error = IndustrialColors.StatusError,
    onError = Color.White,
    errorContainer = IndustrialColors.StatusErrorBg,
    onErrorContainer = Color(0xFF7F1D1D)
)

private val DarkColors = darkColorScheme(
    primary = IndustrialColors.NavyPrimaryDark,
    onPrimary = Color(0xFF081A33),
    primaryContainer = Color(0xFF1A3A63),
    onPrimaryContainer = Color(0xFFDCEAFE),
    secondary = Color(0xFF7EAEE0),
    onSecondary = Color(0xFF0A1F38),
    secondaryContainer = Color(0xFF20344E),
    onSecondaryContainer = Color(0xFFD5E6FA),
    tertiary = Color(0xFF34D399),
    onTertiary = Color(0xFF052E1F),
    background = IndustrialColors.DarkCanvas,
    onBackground = Color(0xFFF1F5F9),
    surface = IndustrialColors.DarkCard,
    onSurface = Color(0xFFF1F5F9),
    surfaceVariant = Color(0xFF1E2D44),
    onSurfaceVariant = Color(0xFF94A3B8),
    outline = IndustrialColors.DarkBorder,
    error = Color(0xFFF87171),
    onError = Color(0xFF450A0A),
    errorContainer = Color(0xFF5C1515),
    onErrorContainer = Color(0xFFFEE2E2)
)

private val IndustrialTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, lineHeight = 28.sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp),
    titleSmall = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 13.5.sp, fontWeight = FontWeight.Normal, lineHeight = 19.sp),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal, lineHeight = 16.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, lineHeight = 14.sp)
)

@Composable
fun SmartMedicineDosingTheme(
    themePreference: ThemePreference = ThemePreference.LIGHT,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.LIGHT -> false
        ThemePreference.DARK -> true
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = IndustrialTypography,
        content = content
    )
}
