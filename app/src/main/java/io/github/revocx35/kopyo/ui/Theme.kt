package io.github.revocx35.kopyo.ui

import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.revocx35.kopyo.R

/** The colours of the web page (app.css). The page's own tone comes from the picture on screen. */
object K {
    val deep = Color(0xFF141A1C)
    val ink = Color.White
    val mut = Color(0xBDFFFFFF)
    val line = Color(0x1AFFFFFF)
    val surf = Color(0x14FFFFFF)
    val surf2 = Color(0x24FFFFFF)
    val surf3 = Color(0x3BFFFFFF)
    val sheet = Color(0xFF1B2123)
    val warn = Color(0xFFFFD08A)
    val bad = Color(0xFFFF9D94)
    val ok = Color(0xFF6FDBA6)
}

private val outfit = FontFamily(listOf(400, 500, 600, 700).map {
    Font(R.font.outfit, FontWeight(it), variationSettings = FontVariation.Settings(FontVariation.weight(it)))
})

private fun style(size: Int, weight: Int = 400, line: Double = 1.4) =
    TextStyle(fontFamily = outfit, fontSize = size.sp, fontWeight = FontWeight(weight), lineHeight = (size * line).sp)

@Composable
fun KopyoTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color.White, onPrimary = Color(0xFF111111), secondary = Color.White, onSecondary = Color(0xFF111111),
            background = K.deep, onBackground = K.ink, surface = K.sheet, onSurface = K.ink, onSurfaceVariant = K.mut,
            surfaceContainer = K.sheet, surfaceContainerHigh = K.sheet, surfaceContainerHighest = Color(0xFF2A3235), surfaceContainerLow = K.sheet,
            outline = Color(0x55FFFFFF), outlineVariant = K.line, error = K.bad,
            secondaryContainer = K.surf3, onSecondaryContainer = K.ink,
        ),
        typography = Typography(
            headlineLarge = style(32, 700, 1.15), headlineMedium = style(26, 700, 1.2), headlineSmall = style(22, 600, 1.2), titleLarge = style(20, 600), titleMedium = style(16, 600),
            titleSmall = style(14, 600), bodyLarge = style(16), bodyMedium = style(15), bodySmall = style(13), labelLarge = style(15, 600),
            labelMedium = style(12, 500), labelSmall = style(11, 500),
        ),
    ) { CompositionLocalProvider(LocalContentColor provides K.ink, content = content) }
}

/** The web page's icons (SHAPES in ui.js): 24 units, drawn with a line of 2. */
object Ico {
    private fun dot(x: Double, y: Double, r: Double) = "M${x - r} ${y}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0"
    private fun box(x: Double, y: Double, w: Double, h: Double, r: Double) =
        "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

    private fun make(name: String, vararg paths: String, fill: Set<Int> = emptySet(), width: Float = 2f) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
            paths.forEachIndexed { i, p ->
                addPath(addPathNodes(p), fill = if (i in fill) SolidColor(Color.White) else null, stroke = SolidColor(Color.White), strokeLineWidth = width,
                    strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
            }
        }.build()

    val play = make("play", "M7 4.5v15l12-7.5z", fill = setOf(0))
    val pause = make("pause", "M8 5v14M16 5v14", width = 3.5f)
    val down = make("down", "M12 4v11m-5-4.5 5 5 5-5M5 20h14")
    val search = make("search", dot(11.0, 11.0, 6.5), "m16 16 4.5 4.5")
    val cc = make("cc", box(3.0, 5.0, 18.0, 14.0, 3.0), "M10 10.5a2 2 0 1 0 0 3M17 10.5a2 2 0 1 0 0 3")
    val back = make("back", "m14 5-7 7 7 7")
    val next = make("next", "M6 5v14l9-7z", "M18.5 5v14", fill = setOf(0))
    val check = make("check", "m5 12.5 4.5 4.5L19 7.5")
    val plus = make("plus", "M12 5v14M5 12h14")
    val minus = make("minus", "M5 12h14")
    val gear = make("gear", "M4 7h9m5 0h2M4 17h2m5 0h9", dot(15.5, 7.0, 2.5), dot(8.5, 17.0, 2.5))
    val sound = make("sound", "M5 9v6M9 6v12M13 9v6M17 4v16M21 10v4")
    val b10 = make("b10", "M4.5 12a7.5 7.5 0 1 0 2.6-5.7L4.5 8.6M4.5 4v4.6h4.6")
    val f10 = make("f10", "M19.5 12a7.5 7.5 0 1 1-2.6-5.7l2.6 2.3M19.5 4v4.6h-4.6")
    val home = make("home", "M4 11.5 12 4.5l8 7M6 10v9.5h12V10")
    val film = make("film", box(3.5, 5.0, 17.0, 14.0, 2.5), "M8 5v14M16 5v14M3.5 12h17")
    val tv = make("tv", box(3.5, 6.5, 17.0, 11.5, 2.5), "M8.5 21h7M9 3l3 3.5L15 3")
    val compass = make("compass", dot(12.0, 12.0, 8.5), "m15.5 8.5-2 5-5 2 2-5z")
    val chevron = make("chevron", "m6 9.5 6 6 6-6")
    val close = make("close", "m6 6 12 12M18 6 6 18")
    val right = make("right", "m9.5 5 7 7-7 7")
    val phone = make("phone", box(6.5, 2.5, 11.0, 19.0, 2.5), "M12 7v7m-2.5-2.5L12 14l2.5-2.5M10.5 18h3")
    val bin = make("bin", "M4.5 7h15M9.5 7V4.5h5V7M6.5 7l1 12.5h9l1-12.5")
    val again = make("again", "M19.5 12a7.5 7.5 0 1 1-2.6-5.7l2.6 2.3M19.5 4v4.6h-4.6")
    val pip = make("pip", box(3.0, 5.0, 18.0, 14.0, 3.0), "M12.5 12h5v3.5h-5z", fill = setOf(1))
    val fit = make("fit", "M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5")
    val eye = make("eye", "M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z", dot(12.0, 12.0, 3.0))
    val folder = make("folder", "M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
}
