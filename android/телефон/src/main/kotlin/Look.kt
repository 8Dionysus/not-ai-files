package work.maister.polka.local

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

@Immutable
class Tones(val dark: Boolean, val ground: Color, val card: Color, val raised: Color, val ink: Color, val soft: Color, val accent: Color, val onAccent: Color, val bad: Color)

private val night = Tones(true, Color(0xFF0F1113), Color(0xFF1A1D21), Color(0xFF262A30), Color(0xFFECEAE6), Color(0xFF9DA1A8), Color(0xFFF0B45B), Color(0xFF241703), Color(0xFFFF9080))
private val day = Tones(false, Color(0xFFF7F5F1), Color(0xFFFFFFFF), Color(0xFFE9E5DD), Color(0xFF1B1C1E), Color(0xFF63666C), Color(0xFF8F5600), Color(0xFFFFFFFF), Color(0xFFB3261E))
val LocalTones = staticCompositionLocalOf { night }

@Composable
fun Look(content: @Composable () -> Unit) {
    val t = if (isSystemInDarkTheme()) night else day
    val base = if (t.dark) darkColorScheme() else lightColorScheme()
    MaterialTheme(base.copy(primary = t.accent, onPrimary = t.onAccent, background = t.ground, onBackground = t.ink, surface = t.ground, onSurface = t.ink,
        surfaceContainer = t.raised, surfaceContainerHigh = t.raised, surfaceContainerLow = t.card, onSurfaceVariant = t.soft, surfaceVariant = t.raised, error = t.bad)) {
        CompositionLocalProvider(LocalTones provides t, LocalContentColor provides t.ink,
            LocalTextSelectionColors provides TextSelectionColors(t.accent, t.accent.copy(.35f)), content = content)
    }
}

/** Цвет рода файла: узнаётся раньше, чем прочитано расширение. */
fun tint(kind: Int, dark: Boolean): Color = when (kind) {
    Kind.SHEET -> if (dark) Color(0xFF7CC796) else Color(0xFF1F7A3F)
    Kind.DOCUMENT -> if (dark) Color(0xFF86B4EA) else Color(0xFF24599B)
    Kind.PDF -> if (dark) Color(0xFFF09A8C) else Color(0xFFB03A2A)
    Kind.ARCHIVE -> if (dark) Color(0xFFD9B77E) else Color(0xFF80591A)
    Kind.TEXT -> if (dark) Color(0xFFB9BDC4) else Color(0xFF50545B)
    Kind.AUDIO -> if (dark) Color(0xFFD79BE0) else Color(0xFF7D3A88)
    Kind.VIDEO, Kind.IMAGE -> if (dark) Color(0xFF7CC5CC) else Color(0xFF1C6B73)
    Kind.APP -> if (dark) Color(0xFFA9A2EC) else Color(0xFF4F45A8)
    Kind.WEB -> if (dark) Color(0xFFF0A974) else Color(0xFF9A4C10)
    else -> if (dark) Color(0xFF9DA1A8) else Color(0xFF63666C)
}

/** Значки одной рукой: сетка 24, линия 1,8, скруглённые концы. */
object Icons {
    private fun line(d: String, fill: Boolean = false) = ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
        .addPath(addPathNodes(d), fill = if (fill) SolidColor(Color.Black) else null, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round).build()
    val search = line("M18,11a7,7 0,1 1,-14 0a7,7 0,1 1,14 0M20.5,20.5l-4.4,-4.4")
    val plus = line("M12,5v14M5,12h14")
    val sort = line("M4,7h16M7,12h10M10,17h4")
    val grid = line("M4.5,4.5h6v6h-6zM13.5,4.5h6v6h-6zM4.5,13.5h6v6h-6zM13.5,13.5h6v6h-6z")
    val rows = line("M9,6h11M9,12h11M9,18h11M4.5,6h0.01M4.5,12h0.01M4.5,18h0.01")
    val down = line("M12,4v11M7,10.5l5,5l5,-5M5,20h14")
    val up = line("M12,20V9M7,13.5l5,-5l5,5M5,4h14")
    val share = line("M12,15V4M8,7.5l4,-4l4,4M7,11H5v9h14v-9h-2")
    val trash = line("M4,7h16M9,7V4h6v3M6.5,7l1,13h9l1,-13")
    val move = line("M3,6h6l2,2.5h10V19H3zM8.5,13.7h6.5M12.5,11.2l2.5,2.5l-2.5,2.5")
    val pencil = line("M4,20l1,-4.2L16.3,4.5l3.2,3.2L8.2,19z")
    val close = line("M6,6l12,12M18,6L6,18")
    val back = line("M15,5l-7,7l7,7")
    val check = line("M5,12.5l4.5,4.5L19,7.5")
    val all = line("M3,12.5l4,4L15,8M12,15.5l1.2,1L21.5,8")
    val outside = line("M13,4h7v7M20,4l-9,9M17,14v6H4V7h6")
    val laptop = line("M5,5h14v10H5zM2.5,19h19")
    val play = line("M8,5.5v13l10.5,-6.5z", true)
    val pause = line("M8.5,6v12M15.5,6v12")
    val folder = line("M3,6.5h6l2,2.5h10V19H3z", true)
    val home = line("M4,11l8,-7l8,7M6,9.5V20h12V9.5M10,20v-5.5h4V20")
    val doc = line("M6,3.5h8l4,4V20.5H6zM13.5,3.5v4.5H18M9,12.5h6M9,16h6")
    val music = line("M9,17.5V5.5l10,-2v12M9,17.5a2.6,2.3 0,1 1,-5.2 0a2.6,2.3 0,1 1,5.2 0M19,15.5a2.6,2.3 0,1 1,-5.2 0a2.6,2.3 0,1 1,5.2 0")
    val picture = line("M4,5h16v14H4zM4,16l4.5,-4.5l4,4l2.5,-2.5l5,4.5M16.5,9h0.01")
    val film = line("M4,5h16v14H4zM10,9v6l5,-3z")
    val disk = line("M4,6h16v12H4zM4,13.5h16M16.5,16h0.01")
    val eye = line("M2.5,12c2.5,-4.5 5.8,-6.5 9.5,-6.5s7,2 9.5,6.5c-2.5,4.5 -5.8,6.5 -9.5,6.5s-7,-2 -9.5,-6.5zM15,12a3,3 0,1 1,-6 0a3,3 0,1 1,6 0")
    val finger = line("M4.5,7.2a9.2,9.2 0 0 1 15,0M6.2,16.5c.3,-1.2 .4,-2.5 .4,-4v-1.6a5.4,5.4 0 0 1 10.8,0v1.6c0,1.6 .1,2.9 .5,4.2M9.1,20c.8,-2.2 1,-4.6 1,-7.4v-1.5a1.9,1.9 0 0 1 3.8,0v1.5c0,2.9 .3,5.3 1.1,7.6")
    val scan = line("M4,8.5V4h4.5M15.5,4H20v4.5M20,15.5V20h-4.5M8.5,20H4v-4.5M8,8h3v3H8zM13,13h3v3h-3zM15.5,8.5h0.01M8.5,15.5h0.01")
    val clock = line("M21,12a9,9 0,1 1,-18 0a9,9 0,1 1,18 0M12,6v6l4,2")
    val star = line("M12,3l2.8,5.7l6.2,.9l-4.5,4.4l1.1,6.2L12,17.3l-5.6,2.9l1.1,-6.2L3,9.6l6.2,-.9z")
    val archive = line("M4,5h16v4H4zM5,9v11h14V9M12,9v5M10,14h4")
    val app = line("M5,8h14v12H5zM8,8L6,4M16,8l2,-4M8.5,12h.01M15.5,12h.01")
    val camera = line("M3,7h5l2,-3h4l2,3h5v13H3zM16,13a4,4 0,1 1,-8 0a4,4 0,1 1,8 0")
    val mic = line("M9,5a3,3 0,0 1,6 0v7a3,3 0,0 1,-6 0zM5,11v1a7,7 0,0 0,14 0v-1M12,19v3M8,22h8")
    val lock = line("M6,10h12v11H6zM8,10V7a4,4 0,0 1,8,0v3M12,15v2")
    val refresh = line("M20,9a8,8 0,1 0,.1,6M20,4v5h-5")
    val send = line("M3,10L21,3l-5,18l-5,-7zM11,14l10,-11")
    val grip = line("M9,5h.01M15,5h.01M9,12h.01M15,12h.01M9,19h.01M15,19h.01")
    val settings = line("M4,7h16M4,17h16M8,4v6M16,14v6")
    val code = line("M8,6l-5,6l5,6M16,6l5,6l-5,6M14,4l-4,16")
    val book = line("M12,5v15M12,5C9,3 5,3 3,4v15c3,-1 6,-1 9,1c3,-2 6,-2 9,-1V4c-2,-1 -6,-1 -9,1")
    val table = line("M3,4h18v16H3zM3,9h18M3,14h18M9,4v16M15,4v16")
    val cube = line("M12,3l9,5v8l-9,5l-9,-5V8zM3,8l9,5l9,-5M12,13v8")
    val font = line("M4,20L10,4h4l6,16M7,14h10")
    val newFolder = line("M3,6h6l2,2.5h10V19H3zM12,11.2v5M9.5,13.7h5")
}
