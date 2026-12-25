package com.retromanager.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.retromanager.R

// ---- Classic palette (kept as named constants) ----
val Navy = Color(0xFF0F1B2D)
val NavyCard = Color(0xFF172A42)
val NavyBar = Color(0xFF132238)
val SkyBlue = Color(0xFF90CAF9)
val AppBarBlue = Color(0xFF3B7DBF)
val ChartColors = listOf(
    Color(0xFF90CAF9), Color(0xFF69DB8B), Color(0xFFE57373),
    Color(0xFFFFB74D), Color(0xFFBA68C8), Color(0xFF78909C), Color(0xFF4DB6AC)
)

/** Visual styles the user can switch between in Settings. */
enum class AppStyle(val labelRes: Int) {
    CLASSIC(R.string.style_classic),
    MINIMAL(R.string.style_minimal),
    SOFT(R.string.style_soft),
    RETRO(R.string.style_retro)
}

@Immutable
class StyleTokens(
    val scheme: ColorScheme,
    val font: FontFamily?,
    val card: Color,
    val cardBorder: Color?,
    val cardShape: Shape,
    val itemShape: Shape,
    val cardElevation: Dp,
    val topBar: Color,
    val onTopBar: Color,
    val navBar: Color,
    val navFloating: Boolean,
    val chart: List<Color>
)

private val classicScheme = darkColorScheme(
    primary = SkyBlue, onPrimary = Color(0xFF0B2540),
    primaryContainer = AppBarBlue, onPrimaryContainer = Color.White,
    secondaryContainer = Color(0xFF244A75), onSecondaryContainer = Color.White,
    background = Navy, onBackground = Color(0xFFE6EEF7),
    surface = Navy, onSurface = Color(0xFFE6EEF7),
    surfaceVariant = NavyCard, onSurfaceVariant = Color(0xFFB8C7DA),
    outline = Color(0xFF3A5273), error = Color(0xFFE05252), onError = Color.White
)

private val minimalScheme = lightColorScheme(
    primary = Color(0xFF2457D6), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3EBFF), onPrimaryContainer = Color(0xFF1F3FA8),
    secondaryContainer = Color(0xFFE3EBFF), onSecondaryContainer = Color(0xFF1F3FA8),
    background = Color(0xFFFAFAF9), onBackground = Color(0xFF1A1A1A),
    surface = Color(0xFFFAFAF9), onSurface = Color(0xFF1A1A1A),
    surfaceVariant = Color(0xFFFFFFFF), onSurfaceVariant = Color(0xFF6B6B66),
    outline = Color(0xFFBDBDB6), outlineVariant = Color(0xFFE6E6E1),
    error = Color(0xFFB42318), onError = Color.White
)

private val softScheme = lightColorScheme(
    primary = Color(0xFF3563E9), onPrimary = Color.White,
    primaryContainer = Color(0xFFE3EBFF), onPrimaryContainer = Color(0xFF1F3FA8),
    secondaryContainer = Color(0xFFE3EBFF), onSecondaryContainer = Color(0xFF1F3FA8),
    background = Color(0xFFEAEFF7), onBackground = Color(0xFF16213A),
    surface = Color(0xFFEAEFF7), onSurface = Color(0xFF16213A),
    surfaceVariant = Color.White, onSurfaceVariant = Color(0xFF52607D),
    outline = Color(0xFFB7C3DD), outlineVariant = Color(0xFFD3DCEE),
    error = Color(0xFFB42318), onError = Color.White
)

private val retroScheme = darkColorScheme(
    primary = Color(0xFF7CFFB2), onPrimary = Color(0xFF0B0F14),
    primaryContainer = Color(0xFF13202B), onPrimaryContainer = Color(0xFF7CFFB2),
    secondaryContainer = Color(0xFF13202B), onSecondaryContainer = Color(0xFF7CFFB2),
    background = Color(0xFF0B0F14), onBackground = Color(0xFFD7E3F4),
    surface = Color(0xFF0B0F14), onSurface = Color(0xFFD7E3F4),
    surfaceVariant = Color(0xFF0B0F14), onSurfaceVariant = Color(0xFF8FA3BA),
    outline = Color(0xFF2C3B4D), outlineVariant = Color(0xFF1F2A37),
    error = Color(0xFFFF6B6B), onError = Color(0xFF0B0F14)
)

private val classicTokens = StyleTokens(
    scheme = classicScheme, font = null,
    card = NavyCard, cardBorder = null, cardShape = RoundedCornerShape(16.dp), itemShape = RoundedCornerShape(12.dp),
    cardElevation = 0.dp, topBar = AppBarBlue, onTopBar = Color.White, navBar = NavyBar, navFloating = false,
    chart = ChartColors
)
private val minimalTokens = StyleTokens(
    scheme = minimalScheme, font = null,
    card = Color(0xFFFAFAF9), cardBorder = Color(0xFFE6E6E1), cardShape = RoundedCornerShape(12.dp), itemShape = RoundedCornerShape(10.dp),
    cardElevation = 0.dp, topBar = Color(0xFFFAFAF9), onTopBar = Color(0xFF1A1A1A), navBar = Color(0xFFFAFAF9), navFloating = false,
    chart = listOf(Color(0xFF2457D6), Color(0xFF7C9CE8), Color(0xFFB3C6F2), Color(0xFF8A8A84), Color(0xFFC9C9C2), Color(0xFF4F6FB8), Color(0xFFD9E2F8))
)
private val softTokens = StyleTokens(
    scheme = softScheme, font = null,
    card = Color.White, cardBorder = null, cardShape = RoundedCornerShape(22.dp), itemShape = RoundedCornerShape(18.dp),
    cardElevation = 3.dp, topBar = Color(0xFFEAEFF7), onTopBar = Color(0xFF16213A), navBar = Color.White, navFloating = true,
    chart = listOf(Color(0xFF3563E9), Color(0xFF6FCF97), Color(0xFFF2994A), Color(0xFFBB6BD9), Color(0xFF56CCF2), Color(0xFFEB5757), Color(0xFF9AA8C7))
)
private val retroTokens = StyleTokens(
    scheme = retroScheme, font = FontFamily.Monospace,
    card = Color(0xFF0B0F14), cardBorder = Color(0xFF1F2A37), cardShape = RoundedCornerShape(0.dp), itemShape = RoundedCornerShape(0.dp),
    cardElevation = 0.dp, topBar = Color(0xFF0B0F14), onTopBar = Color(0xFF7CFFB2), navBar = Color(0xFF0B0F14), navFloating = false,
    chart = listOf(Color(0xFF7CFFB2), Color(0xFF5CC8FF), Color(0xFFFFD166), Color(0xFFFF6B6B), Color(0xFFB794F6), Color(0xFF8FA3BA), Color(0xFF4DB6AC))
)

fun tokensFor(style: AppStyle): StyleTokens = when (style) {
    AppStyle.CLASSIC -> classicTokens
    AppStyle.MINIMAL -> minimalTokens
    AppStyle.SOFT -> softTokens
    AppStyle.RETRO -> retroTokens
}

val LocalStyle = staticCompositionLocalOf { classicTokens }

private fun Typography.withFont(f: FontFamily) = copy(
    displayLarge = displayLarge.copy(fontFamily = f), displayMedium = displayMedium.copy(fontFamily = f),
    displaySmall = displaySmall.copy(fontFamily = f), headlineLarge = headlineLarge.copy(fontFamily = f),
    headlineMedium = headlineMedium.copy(fontFamily = f), headlineSmall = headlineSmall.copy(fontFamily = f),
    titleLarge = titleLarge.copy(fontFamily = f), titleMedium = titleMedium.copy(fontFamily = f),
    titleSmall = titleSmall.copy(fontFamily = f), bodyLarge = bodyLarge.copy(fontFamily = f),
    bodyMedium = bodyMedium.copy(fontFamily = f), bodySmall = bodySmall.copy(fontFamily = f),
    labelLarge = labelLarge.copy(fontFamily = f), labelMedium = labelMedium.copy(fontFamily = f),
    labelSmall = labelSmall.copy(fontFamily = f)
)

@Composable
fun RetroTheme(style: AppStyle, content: @Composable () -> Unit) {
    val t = tokensFor(style)
    val typography = Typography().let { base -> if (t.font != null) base.withFont(t.font) else base }
    CompositionLocalProvider(LocalStyle provides t) {
        MaterialTheme(colorScheme = t.scheme, typography = typography, content = content)
    }
}

/** Card that follows the selected visual style (colour, border, corners, elevation). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StyledCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val s = LocalStyle.current
    val colors = CardDefaults.cardColors(containerColor = s.card)
    val elevation = CardDefaults.cardElevation(defaultElevation = s.cardElevation)
    val border = s.cardBorder?.let { BorderStroke(1.dp, it) }
    if (onClick != null) {
        Card(onClick, modifier, shape = s.itemShape, colors = colors, elevation = elevation, border = border, content = content)
    } else {
        Card(modifier, shape = s.itemShape, colors = colors, elevation = elevation, border = border, content = content)
    }
}
