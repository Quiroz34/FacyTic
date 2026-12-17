package com.tiketefactura.ui.theme

import android.app.Activity
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.lightColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

private val LightColorScheme = lightColorScheme(
    primary = Primary,
    onPrimary = androidx.compose.ui.graphics.Color.White,
    primaryContainer = androidx.compose.ui.graphics.Color(0xFFD8EFEB),
    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF073F3C),
    secondary = Secondary,
    onSecondary = androidx.compose.ui.graphics.Color.White,
    tertiary = Success,
    background = Background,
    surface = Surface,
    secondaryContainer = androidx.compose.ui.graphics.Color(0xFFE0EFEC),
    onSecondaryContainer = androidx.compose.ui.graphics.Color(0xFF164A46),
    surfaceContainerLowest = androidx.compose.ui.graphics.Color.White,
    surfaceContainerLow = androidx.compose.ui.graphics.Color(0xFFFBFCFA),
    surfaceContainer = androidx.compose.ui.graphics.Color(0xFFF0F4F2),
    surfaceContainerHigh = androidx.compose.ui.graphics.Color(0xFFE9EFEC),
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceLight,
    onSurfaceVariant = TextSecondary,
    outline = androidx.compose.ui.graphics.Color(0xFF74817E),
    outlineVariant = Border,
    error = Error
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp)
)

private fun accent(name: String) = when (name) {
    "Azul" -> Color(0xFF245EA8)
    "Morado" -> Color(0xFF7452A8)
    "Naranja" -> Color(0xFFA65316)
    else -> Primary
}

private fun lightScheme(name: String): androidx.compose.material3.ColorScheme {
    val primary = accent(name)
    return LightColorScheme.copy(
        primary = primary,
        secondary = primary.copy(alpha = .86f),
        primaryContainer = primary.copy(alpha = .14f),
        onPrimaryContainer = primary
    )
}

private fun darkScheme(name: String): androidx.compose.material3.ColorScheme {
    val primary = when (name) {
        "Azul" -> Color(0xFF9BC1FF)
        "Morado" -> Color(0xFFD4B7FF)
        "Naranja" -> Color(0xFFFFB783)
        else -> Color(0xFF78D8CE)
    }
    return darkColorScheme(
        primary = primary.copy(alpha = .92f),
        secondary = primary.copy(alpha = .78f),
        primaryContainer = primary.copy(alpha = .34f),
        background = Color(0xFF101513),
        surface = Color(0xFF171D1A),
        surfaceContainerLow = Color(0xFF1B221F),
        surfaceContainer = Color(0xFF202824),
        surfaceContainerHigh = Color(0xFF27302C),
        outlineVariant = Color(0xFF3A4540)
    )
}

@Composable
fun TiketeFacturaTheme(
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences("appearance", android.content.Context.MODE_PRIVATE) }
    var palette by remember { mutableStateOf(preferences.getString("palette", "Esmeralda") ?: "Esmeralda") }
    var dark by remember { mutableStateOf(preferences.getBoolean("dark", false)) }
    var rounded by remember { mutableStateOf(preferences.getBoolean("rounded", true)) }
    DisposableEffect(preferences) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
            if (key == "palette") palette = prefs.getString("palette", "Esmeralda") ?: "Esmeralda"
            if (key == "dark") dark = prefs.getBoolean("dark", false)
            if (key == "rounded") rounded = prefs.getBoolean("rounded", true)
        }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        onDispose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    val colorScheme = if (dark) darkScheme(palette) else lightScheme(palette)
    val shapes = if (rounded) AppShapes else Shapes(
        extraSmall = RoundedCornerShape(4.dp), small = RoundedCornerShape(6.dp), medium = RoundedCornerShape(8.dp), large = RoundedCornerShape(12.dp), extraLarge = RoundedCornerShape(16.dp)
    )
    val view = LocalView.current
    if (!view.isInEditMode) {
        @Suppress("DEPRECATION") // Se conserva para Android anteriores a la política edge-to-edge obligatoria.
        SideEffect {
            val window = (view.context as Activity).window
            window.statusBarColor = colorScheme.background.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = shapes,
        content = content
    )
}
