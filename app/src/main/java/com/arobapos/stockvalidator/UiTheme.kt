package com.arobapos.stockvalidator

import android.content.Context
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Persists the user's dark/light preference (defaults to dark "Ocean Night" mode). */
object ThemePrefs {
    var darkMode by mutableStateOf(true)
        private set

    fun init(ctx: Context) {
        darkMode = ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).getBoolean("dark_mode", true)
    }

    fun setDark(ctx: Context, dark: Boolean) {
        darkMode = dark
        ctx.getSharedPreferences("ui", Context.MODE_PRIVATE).edit().putBoolean("dark_mode", dark).apply()
    }
}

/** Coast & Calm palette adapted from Workspace 5 (Ocean Deep Blue + Warm Sand + Ivory Breeze). */
data class CoastalPalette(
    val isDark: Boolean,
    val Background: Color,
    val Surface: Color,
    val SurfaceElevated: Color,
    val SurfaceHighlight: Color,
    val DockBackground: Color,
    val Border: Color,
    val Divider: Color,

    val TextPrimary: Color,
    val TextSecondary: Color,
    val TextMuted: Color,

    val OceanPrimary: Color,
    val OceanDeep: Color,
    val OceanDark: Color,
    val OceanText: Color,
    val OceanContainer: Color,
    val OceanBorder: Color,
    val Ivory: Color,
    val SandLight: Color,
    val Sand: Color,
    val SandDeep: Color,
    val SandContainer: Color,
    val SandBorder: Color,

    val Emerald: Color,
    val EmeraldBright: Color,
    val EmeraldContainer: Color,
    val EmeraldBorder: Color,

    val Amber: Color,
    val AmberContainer: Color,
    val AmberBorder: Color,

    val Danger: Color,
    val DangerContainer: Color,
    val DangerBorder: Color,

    val AccentBlue: Color,
    val AccentBlueContainer: Color,
    val AccentPurple: Color,
    val AccentPurpleContainer: Color,
) {
    val HeroBrush: Brush
        get() = Brush.linearGradient(listOf(OceanPrimary, OceanDeep, OceanDark))

    val EmeraldBrush: Brush
        get() = Brush.linearGradient(listOf(Color(0xFF10B981), Color(0xFF059669)))
}

val OceanNightPalette = CoastalPalette(
    isDark = true,
    Background = Color(0xFF111820),       // deep midnight ocean
    Surface = Color(0xFF1B2632),          // dark coastal card
    SurfaceElevated = Color(0xFF253341),  // elevated dark card
    SurfaceHighlight = Color(0xFF314252), // highlight dark
    DockBackground = Color(0xFA16202B),   // floating dock dark
    Border = Color(0xFF314252),           // subtle dark border
    Divider = Color(0xFF253341),          // subtle dark divider

    TextPrimary = Color(0xFFF8EFE5),      // ivory
    TextSecondary = Color(0xFFD6C3AC),    // sand-300
    TextMuted = Color(0xFF8FA7BA),        // ocean-300/400 muted

    OceanPrimary = Color(0xFF5D768B),     // ocean-500
    OceanDeep = Color(0xFF4B6275),        // ocean-600
    OceanDark = Color(0xFF374A5A),        // coastal-hero end
    OceanText = Color(0xFFA4BACD),        // ocean-300 (readable on dark)
    OceanContainer = Color(0xFF22303C),   // ocean tint dark
    OceanBorder = Color(0xFF4B6275),      // ocean-600
    Ivory = Color(0xFFF8EFE5),
    SandLight = Color(0xFFF2E9DE),        // sand-100
    Sand = Color(0xFFC8B39B),             // sand-400
    SandDeep = Color(0xFFB59B7E),         // sand-500
    SandContainer = Color(0xFF2E373E),    // warm dark ocean-sand card
    SandBorder = Color(0xFF6B6256),       // subtle warm sand border dark

    Emerald = Color(0xFF10B981),
    EmeraldBright = Color(0xFF6EE7B7),
    EmeraldContainer = Color(0xFF163834),
    EmeraldBorder = Color(0xFF1F574E),

    Amber = Color(0xFFFCD34D),
    AmberContainer = Color(0xFF362E22),
    AmberBorder = Color(0xFF7A5D28),

    Danger = Color(0xFFFDA4AF),
    DangerContainer = Color(0xFF3A232C),
    DangerBorder = Color(0xFF7D3443),

    AccentBlue = Color(0xFF7DD3FC),
    AccentBlueContainer = Color(0xFF1C3545),
    AccentPurple = Color(0xFFD8B4FE),
    AccentPurpleContainer = Color(0xFF312645),
)

val IvoryBreezePalette = CoastalPalette(
    isDark = false,
    Background = Color(0xFFF6EFE6),       // warm ivory breeze canvas
    Surface = Color(0xFFFFFFFF),          // crisp white light cards
    SurfaceElevated = Color(0xFFF3EAE0),  // soft warm ivory
    SurfaceHighlight = Color(0xFFE8DACB), // warm sand highlight
    DockBackground = Color(0xFAFFFFFF),   // crisp white floating dock
    Border = Color(0xFFE2D3C1),           // warm sand border
    Divider = Color(0xFFECE0D3),          // soft divider

    TextPrimary = Color(0xFF27343F),      // ocean-900
    TextSecondary = Color(0xFF4B6275),    // ocean-600
    TextMuted = Color(0xFF5B7388),        // WCAG AA readable muted ocean on white/ivory

    OceanPrimary = Color(0xFF5D768B),     // ocean-500
    OceanDeep = Color(0xFF4B6275),        // ocean-600
    OceanDark = Color(0xFF374A5A),        // coastal-hero end
    OceanText = Color(0xFF3D5060),        // ocean-700 (readable on light)
    OceanContainer = Color(0xFFE3EAF0),   // ocean-100
    OceanBorder = Color(0xFFA4BACD),      // ocean-300
    Ivory = Color(0xFFF8EFE5),
    SandLight = Color(0xFFFAF6F1),
    Sand = Color(0xFFC8B39B),
    SandDeep = Color(0xFF7D644B),         // WCAG AA warm sand heading on SandContainer
    SandContainer = Color(0xFFF2E9DE),    // sand-100 (warm price card)
    SandBorder = Color(0xFFD6C3AC),       // sand-300

    Emerald = Color(0xFF059669),
    EmeraldBright = Color(0xFF047857),
    EmeraldContainer = Color(0xFFE0F5EC),
    EmeraldBorder = Color(0xFFA7DFC6),

    Amber = Color(0xFF92400E),
    AmberContainer = Color(0xFFFEF3DC),
    AmberBorder = Color(0xFFE6C07B),

    Danger = Color(0xFFBE123C),
    DangerContainer = Color(0xFFFDE8EC),
    DangerBorder = Color(0xFFF4B4C2),

    AccentBlue = Color(0xFF0369A1),
    AccentBlueContainer = Color(0xFFE0F2FE),
    AccentPurple = Color(0xFF7E22CE),
    AccentPurpleContainer = Color(0xFFF3E8FF),
)

val LocalAppColors = staticCompositionLocalOf { OceanNightPalette }

/** Drop-in dynamic accessor so all screens seamlessly adapt to Dark ("Ocean Night") & Light ("Ivory Breeze"). */
object AppColors {
    private val c: CoastalPalette
        @Composable @ReadOnlyComposable get() = LocalAppColors.current

    val isDark @Composable @ReadOnlyComposable get() = c.isDark
    val Background @Composable @ReadOnlyComposable get() = c.Background
    val Surface @Composable @ReadOnlyComposable get() = c.Surface
    val SurfaceElevated @Composable @ReadOnlyComposable get() = c.SurfaceElevated
    val SurfaceHighlight @Composable @ReadOnlyComposable get() = c.SurfaceHighlight
    val DockBackground @Composable @ReadOnlyComposable get() = c.DockBackground
    val Border @Composable @ReadOnlyComposable get() = c.Border
    val Divider @Composable @ReadOnlyComposable get() = c.Divider

    val TextPrimary @Composable @ReadOnlyComposable get() = c.TextPrimary
    val TextSecondary @Composable @ReadOnlyComposable get() = c.TextSecondary
    val TextMuted @Composable @ReadOnlyComposable get() = c.TextMuted

    val OceanPrimary @Composable @ReadOnlyComposable get() = c.OceanPrimary
    val OceanDeep @Composable @ReadOnlyComposable get() = c.OceanDeep
    val OceanDark @Composable @ReadOnlyComposable get() = c.OceanDark
    val OceanText @Composable @ReadOnlyComposable get() = c.OceanText
    val OceanContainer @Composable @ReadOnlyComposable get() = c.OceanContainer
    val OceanBorder @Composable @ReadOnlyComposable get() = c.OceanBorder
    val Ivory @Composable @ReadOnlyComposable get() = c.Ivory
    val SandLight @Composable @ReadOnlyComposable get() = c.SandLight
    val Sand @Composable @ReadOnlyComposable get() = c.Sand
    val SandDeep @Composable @ReadOnlyComposable get() = c.SandDeep
    val SandContainer @Composable @ReadOnlyComposable get() = c.SandContainer
    val SandBorder @Composable @ReadOnlyComposable get() = c.SandBorder
    val HeroBrush @Composable @ReadOnlyComposable get() = c.HeroBrush
    val EmeraldBrush @Composable @ReadOnlyComposable get() = c.EmeraldBrush

    val Emerald @Composable @ReadOnlyComposable get() = c.Emerald
    val EmeraldBright @Composable @ReadOnlyComposable get() = c.EmeraldBright
    val EmeraldContainer @Composable @ReadOnlyComposable get() = c.EmeraldContainer
    val EmeraldBorder @Composable @ReadOnlyComposable get() = c.EmeraldBorder

    val Amber @Composable @ReadOnlyComposable get() = c.Amber
    val AmberContainer @Composable @ReadOnlyComposable get() = c.AmberContainer
    val AmberBorder @Composable @ReadOnlyComposable get() = c.AmberBorder

    val Danger @Composable @ReadOnlyComposable get() = c.Danger
    val DangerContainer @Composable @ReadOnlyComposable get() = c.DangerContainer
    val DangerBorder @Composable @ReadOnlyComposable get() = c.DangerBorder

    val AccentBlue @Composable @ReadOnlyComposable get() = c.AccentBlue
    val AccentBlueContainer @Composable @ReadOnlyComposable get() = c.AccentBlueContainer
    val AccentPurple @Composable @ReadOnlyComposable get() = c.AccentPurple
    val AccentPurpleContainer @Composable @ReadOnlyComposable get() = c.AccentPurpleContainer
}

private val PosDarkColorScheme = darkColorScheme(
    primary = OceanNightPalette.OceanPrimary,
    onPrimary = OceanNightPalette.Ivory,
    primaryContainer = OceanNightPalette.SurfaceElevated,
    onPrimaryContainer = OceanNightPalette.Ivory,
    secondary = OceanNightPalette.Sand,
    onSecondary = Color(0xFF19232C),
    secondaryContainer = OceanNightPalette.SurfaceElevated,
    onSecondaryContainer = OceanNightPalette.TextPrimary,
    tertiary = OceanNightPalette.Amber,
    onTertiary = Color(0xFF261900),
    tertiaryContainer = OceanNightPalette.AmberContainer,
    onTertiaryContainer = OceanNightPalette.Amber,
    background = OceanNightPalette.Background,
    onBackground = OceanNightPalette.TextPrimary,
    surface = OceanNightPalette.Surface,
    onSurface = OceanNightPalette.TextPrimary,
    surfaceVariant = OceanNightPalette.SurfaceElevated,
    onSurfaceVariant = OceanNightPalette.TextSecondary,
    surfaceContainerLowest = OceanNightPalette.Background,
    surfaceContainerLow = OceanNightPalette.Surface,
    surfaceContainer = OceanNightPalette.Surface,
    surfaceContainerHigh = OceanNightPalette.SurfaceElevated,
    surfaceContainerHighest = OceanNightPalette.SurfaceHighlight,
    outline = OceanNightPalette.Border,
    outlineVariant = OceanNightPalette.Divider,
    error = OceanNightPalette.Danger,
    onError = Color(0xFF310B0E),
    errorContainer = OceanNightPalette.DangerContainer,
    onErrorContainer = OceanNightPalette.Danger,
)

private val PosLightColorScheme = lightColorScheme(
    primary = IvoryBreezePalette.OceanPrimary,
    onPrimary = IvoryBreezePalette.Ivory,
    primaryContainer = IvoryBreezePalette.SurfaceElevated,
    onPrimaryContainer = IvoryBreezePalette.TextPrimary,
    secondary = IvoryBreezePalette.SandDeep,
    onSecondary = IvoryBreezePalette.Ivory,
    secondaryContainer = IvoryBreezePalette.SurfaceElevated,
    onSecondaryContainer = IvoryBreezePalette.TextPrimary,
    tertiary = IvoryBreezePalette.Amber,
    onTertiary = Color.White,
    tertiaryContainer = IvoryBreezePalette.AmberContainer,
    onTertiaryContainer = IvoryBreezePalette.Amber,
    background = IvoryBreezePalette.Background,
    onBackground = IvoryBreezePalette.TextPrimary,
    surface = IvoryBreezePalette.Surface,
    onSurface = IvoryBreezePalette.TextPrimary,
    surfaceVariant = IvoryBreezePalette.SurfaceElevated,
    onSurfaceVariant = IvoryBreezePalette.TextSecondary,
    surfaceContainerLowest = IvoryBreezePalette.Surface,
    surfaceContainerLow = IvoryBreezePalette.Surface,
    surfaceContainer = IvoryBreezePalette.Surface,
    surfaceContainerHigh = IvoryBreezePalette.SurfaceElevated,
    surfaceContainerHighest = IvoryBreezePalette.SurfaceHighlight,
    outline = IvoryBreezePalette.Border,
    outlineVariant = IvoryBreezePalette.Divider,
    error = IvoryBreezePalette.Danger,
    onError = Color.White,
    errorContainer = IvoryBreezePalette.DangerContainer,
    onErrorContainer = IvoryBreezePalette.Danger,
)

private val PosTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp),
    titleLarge = TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.2).sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
)

@Composable
fun StockValidatorTheme(darkTheme: Boolean = ThemePrefs.darkMode, content: @Composable () -> Unit) {
    val palette = if (darkTheme) OceanNightPalette else IvoryBreezePalette
    val scheme = if (darkTheme) PosDarkColorScheme else PosLightColorScheme
    CompositionLocalProvider(LocalAppColors provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = PosTypography,
            content = content,
        )
    }
}

/** Crisp, dependency-free vector icons so we don't need material-icons-extended. */
object AppIcons {
    val Back: ImageVector by lazy {
        icon("Back") {
            stroke(2.2f) {
                moveTo(15f, 6f)
                lineTo(9f, 12f)
                lineTo(15f, 18f)
            }
        }
    }

    val ChevronRight: ImageVector by lazy {
        icon("ChevronRight") {
            stroke(2.1f) {
                moveTo(9.5f, 6f)
                lineTo(15.5f, 12f)
                lineTo(9.5f, 18f)
            }
        }
    }

    val ChevronDown: ImageVector by lazy {
        icon("ChevronDown") {
            stroke(2.1f) {
                moveTo(6f, 9.5f)
                lineTo(12f, 15.5f)
                lineTo(18f, 9.5f)
            }
        }
    }

    val Edit: ImageVector by lazy {
        icon("Edit") {
            stroke(1.9f) {
                moveTo(4f, 20f); lineTo(8.2f, 19f); lineTo(19.2f, 8f); lineTo(16f, 4.8f); lineTo(5f, 15.8f); close()
                moveTo(13.8f, 7f); lineTo(17f, 10.2f)
            }
        }
    }

    val Trash: ImageVector by lazy {
        icon("Trash") {
            stroke(1.9f) {
                moveTo(4f, 7f); lineTo(20f, 7f)
                moveTo(9f, 7f); lineTo(9f, 4.5f); lineTo(15f, 4.5f); lineTo(15f, 7f)
                moveTo(6.5f, 7f); lineTo(7.5f, 19.5f); lineTo(16.5f, 19.5f); lineTo(17.5f, 7f)
                moveTo(10f, 11f); lineTo(10f, 16f)
                moveTo(14f, 11f); lineTo(14f, 16f)
            }
        }
    }

    val Copy: ImageVector by lazy {
        icon("Copy") {
            stroke(1.9f) {
                moveTo(9f, 9f); lineTo(19f, 9f); lineTo(19f, 19f); lineTo(9f, 19f); close()
                moveTo(5f, 15f); lineTo(5f, 5f); lineTo(15f, 5f)
            }
        }
    }

    val Settings: ImageVector by lazy {
        icon("Settings") {
            stroke(2f) {
                moveTo(19f, 12f)
                arcTo(7f, 7f, 0f, true, true, 5f, 12f)
                arcTo(7f, 7f, 0f, true, true, 19f, 12f)
                moveTo(14.5f, 12f)
                arcTo(2.5f, 2.5f, 0f, true, true, 9.5f, 12f)
                arcTo(2.5f, 2.5f, 0f, true, true, 14.5f, 12f)
                moveTo(19.00f, 12.00f); lineTo(22.00f, 12.00f)
                moveTo(16.95f, 16.95f); lineTo(19.07f, 19.07f)
                moveTo(12.00f, 19.00f); lineTo(12.00f, 22.00f)
                moveTo(7.05f, 16.95f); lineTo(4.93f, 19.07f)
                moveTo(5.00f, 12.00f); lineTo(2.00f, 12.00f)
                moveTo(7.05f, 7.05f); lineTo(4.93f, 4.93f)
                moveTo(12.00f, 5.00f); lineTo(12.00f, 2.00f)
                moveTo(16.95f, 7.05f); lineTo(19.07f, 4.93f)
            }
        }
    }

    val Sun: ImageVector by lazy {
        icon("Sun") {
            stroke(2f) {
                moveTo(16f, 12f)
                arcTo(4f, 4f, 0f, true, true, 8f, 12f)
                arcTo(4f, 4f, 0f, true, true, 16f, 12f)
                moveTo(12f, 3f); lineTo(12f, 5f)
                moveTo(12f, 19f); lineTo(12f, 21f)
                moveTo(3f, 12f); lineTo(5f, 12f)
                moveTo(19f, 12f); lineTo(21f, 12f)
                moveTo(5.6f, 5.6f); lineTo(7.1f, 7.1f)
                moveTo(16.9f, 16.9f); lineTo(18.4f, 18.4f)
                moveTo(18.4f, 5.6f); lineTo(16.9f, 7.1f)
                moveTo(7.1f, 16.9f); lineTo(5.6f, 18.4f)
            }
        }
    }

    val Moon: ImageVector by lazy {
        icon("Moon") {
            stroke(2f) {
                moveTo(20f, 14.5f)
                arcTo(8.2f, 8.2f, 0f, true, true, 9.5f, 4f)
                arcTo(6.4f, 6.4f, 0f, false, false, 20f, 14.5f)
                close()
            }
        }
    }

    val Search: ImageVector by lazy {
        icon("Search") {
            stroke(2f) {
                moveTo(17.5f, 11f)
                arcTo(6.5f, 6.5f, 0f, true, true, 4.5f, 11f)
                arcTo(6.5f, 6.5f, 0f, true, true, 17.5f, 11f)
                moveTo(16f, 16f)
                lineTo(20.5f, 20.5f)
            }
        }
    }

    val Close: ImageVector by lazy {
        icon("Close") {
            stroke(2.2f) {
                moveTo(6f, 6f); lineTo(18f, 18f)
                moveTo(18f, 6f); lineTo(6f, 18f)
            }
        }
    }

    val Plus: ImageVector by lazy {
        icon("Plus") {
            stroke(2.4f) {
                moveTo(12f, 5f); lineTo(12f, 19f)
                moveTo(5f, 12f); lineTo(19f, 12f)
            }
        }
    }

    val Check: ImageVector by lazy {
        icon("Check") {
            stroke(2.4f) {
                moveTo(5f, 12.5f)
                lineTo(9.8f, 17.2f)
                lineTo(19.2f, 7.2f)
            }
        }
    }

    val Torch: ImageVector by lazy {
        icon("Torch") {
            stroke(1.9f) {
                moveTo(13f, 2.5f)
                lineTo(6f, 13f)
                lineTo(12f, 13f)
                lineTo(11f, 21.5f)
                lineTo(18f, 11f)
                lineTo(12f, 11f)
                close()
            }
        }
    }

    val Keyboard: ImageVector by lazy {
        icon("Keyboard") {
            stroke(1.8f) {
                moveTo(3.5f, 6.5f)
                lineTo(20.5f, 6.5f)
                lineTo(20.5f, 17.5f)
                lineTo(3.5f, 17.5f)
                close()
                moveTo(7f, 10f); lineTo(7.5f, 10f)
                moveTo(10.5f, 10f); lineTo(11f, 10f)
                moveTo(14f, 10f); lineTo(14.5f, 10f)
                moveTo(17f, 10f); lineTo(17.5f, 10f)
                moveTo(8f, 14f); lineTo(16f, 14f)
            }
        }
    }

    val ListIcon: ImageVector by lazy {
        icon("ListIcon") {
            stroke(2f) {
                moveTo(8f, 6.5f); lineTo(20f, 6.5f)
                moveTo(8f, 12f); lineTo(20f, 12f)
                moveTo(8f, 17.5f); lineTo(20f, 17.5f)
                moveTo(4f, 6.5f); lineTo(4.5f, 6.5f)
                moveTo(4f, 12f); lineTo(4.5f, 12f)
                moveTo(4f, 17.5f); lineTo(4.5f, 17.5f)
            }
        }
    }

    val Share: ImageVector by lazy {
        icon("Share") {
            stroke(2f) {
                moveTo(12f, 15f); lineTo(12f, 4.5f)
                moveTo(8f, 8.5f); lineTo(12f, 4.5f); lineTo(16f, 8.5f)
                moveTo(5f, 14.5f); lineTo(5f, 19f); lineTo(19f, 19f); lineTo(19f, 14.5f)
            }
        }
    }

    val Download: ImageVector by lazy {
        icon("Download") {
            stroke(2f) {
                moveTo(12f, 4.5f); lineTo(12f, 15f)
                moveTo(8f, 11f); lineTo(12f, 15f); lineTo(16f, 11f)
                moveTo(5f, 18.5f); lineTo(19f, 18.5f)
            }
        }
    }

    val Barcode: ImageVector by lazy {
        icon("Barcode") {
            stroke(2f) {
                moveTo(4f, 6f); lineTo(4f, 18f)
                moveTo(8f, 6f); lineTo(8f, 18f)
                moveTo(12f, 6f); lineTo(12f, 18f)
                moveTo(16f, 6f); lineTo(16f, 18f)
                moveTo(20f, 6f); lineTo(20f, 18f)
            }
        }
    }

    private inline fun icon(name: String, block: ImageVector.Builder.() -> Unit): ImageVector =
        ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        ).apply(block).build()

    private inline fun ImageVector.Builder.stroke(
        width: Float,
        block: androidx.compose.ui.graphics.vector.PathBuilder.() -> Unit,
    ) {
        path(
            fill = null,
            stroke = SolidColor(Color.White),
            strokeLineWidth = width,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
            pathBuilder = block,
        )
    }
}
