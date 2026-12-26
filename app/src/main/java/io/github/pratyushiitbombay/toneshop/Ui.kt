package io.github.pratyushiitbombay.toneshop

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Same colours as the Mac app's dark look (web/app.css :root). */
object C {
    val bg = Color(0xFF141414)
    val panel = Color(0xFF1A1A1C)
    val card = Color(0xFF1C1C1F)
    val raised = Color(0xFF26262A)
    val field = Color(0xFF1F1F22)
    val deep = Color(0xFF19191B)
    val ink = Color(0xFFF2F0EC)
    val ink2 = Color(0xFFA8A5A0)
    val ink3 = Color(0xFF8C8985)
    val accent = Color(0xFFF2A33A)
    val accentInk = Color(0xFF1C1305)
    val line = Color(0x14FFFFFF)
    val line2 = Color(0x24FFFFFF)
    val onBg = Color(0x1AFFFFFF)
    val onBd = Color(0x73FFFFFF)
    val wave = Color(0xFF5F594F)
    val waveSel = Color(0xFFF2C27A)
    val danger = Color(0xFFEF6A5A)
    val ok = Color(0xFF3FA672)
    val okInk = Color(0xFF7FCF9F)
}

/** Song tile colour, like the Mac app's TILE(hue): same lightness, hue from the song id. */
fun tileColor(id: String): Color {
    val hues = floatArrayOf(50f, 285f, 205f, 335f, 22f, 150f, 310f)
    val h = hues[(id.hashCode() and 0x7fffffff) % hues.size]
    return Color.hsl(h, 0.42f, 0.36f)
}

/** Stroke icons drawn from 24×24 SVG path data, like the Mac app's symbols. No emoji. */
object Icons {
    private fun icon(name: String, vararg paths: String, fill: Boolean = false, stroke: Float = 2f): ImageVector {
        val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
        paths.forEach { d ->
            b.addPath(
                pathData = PathParser().parsePathString(d).toNodes(),
                pathFillType = PathFillType.NonZero,
                fill = if (fill) SolidColor(Color.White) else null,
                stroke = if (fill) null else SolidColor(Color.White),
                strokeLineWidth = stroke,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return b.build()
    }

    val logo = icon("logo", "M3 12h2M7 8v8M11 4v16M15 7v10M19 10v4")
    val note = icon("note", "M9 18V5l12-2v13", "M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0", "M21 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0")
    val chevron = icon("chevron", "M9 6l6 6-6 6")
    val back = icon("back", "M15 6l-6 6 6 6")
    val plus = icon("plus", "M12 5v14M5 12h14")
    val bell = icon("bell", "M18 8a6 6 0 0 0-12 0c0 7-3 9-3 9h18s-3-2-3-9", "M13.7 21a2 2 0 0 1-3.4 0")
    val play = icon("play", "M7 4.5v15l13-7.5z", fill = true)
    val pause = icon("pause", "M6 4h4v16H6zM14 4h4v16h-4z", fill = true)
    val star = icon("star", "M12 3l2.6 5.6 6 .7-4.5 4.1 1.2 6L12 16.4 6.7 19.4l1.2-6L3.4 9.3l6-.7z")
    val check = icon("check", "M5 12l5 5 9-10", stroke = 2.5f)
    val share = icon("share", "M4 12v7a1 1 0 0 0 1 1h14a1 1 0 0 0 1-1v-7", "M16 6l-4-4-4 4", "M12 2v13")
    val close = icon("close", "M6 6l12 12M18 6L6 18")
    val trash = icon("trash", "M4 7h16", "M10 11v6M14 11v6", "M6 7l1 12a2 2 0 0 0 2 2h6a2 2 0 0 0 2-2l1-12", "M9 7V4h6v3")
    val pencil = icon("pencil", "M4 20h4L19 9l-4-4L4 16v4z", "M14 6l4 4")
    val link = icon("link", "M10 13a5 5 0 0 0 7.5.5l3-3a5 5 0 0 0-7-7l-1.7 1.7", "M14 11a5 5 0 0 0-7.5-.5l-3 3a5 5 0 0 0 7 7l1.7-1.7")
}
