package com.openvibes.deskgeist.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** Thin stroke icons on a 24 grid, from the paths in the web app (js/ui.js, `P`). Tint them with the Icon's colour. */
private class Draw(name: String) {
    val b = ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)

    fun path(d: String, filled: Boolean = false): Draw {
        val nodes = PathParser().parsePathString(d).toNodes()
        if (filled) b.addPath(nodes, fill = SolidColor(Color.Black))
        else b.addPath(nodes, stroke = SolidColor(Color.Black), strokeLineWidth = 1.8f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round)
        return this
    }

    fun circle(cx: Float, cy: Float, r: Float, filled: Boolean = false) =
        path("M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0", filled)

    fun rect(x: Float, y: Float, w: Float, h: Float, rx: Float, filled: Boolean = false) =
        path("M${x + rx} ${y}h${w - 2 * rx}a$rx $rx 0 0 1 $rx $rx v${h - 2 * rx}a$rx $rx 0 0 1 ${-rx} $rx h${-(w - 2 * rx)}a$rx $rx 0 0 1 ${-rx} ${-rx} v${-(h - 2 * rx)}a$rx $rx 0 0 1 $rx ${-rx}z", filled)

    fun build(): ImageVector = b.build()
}

private fun icon(name: String, f: Draw.() -> Unit): Lazy<ImageVector> = lazy { Draw(name).apply(f).build() }

object Ic {
    val plus by icon("plus") { path("M12 5v14M5 12h14") }
    val x by icon("x") { path("M6 6l12 12M18 6L6 18") }
    val send by icon("send") { path("M12 19V6M6 11.5L12 5.5l6 6") }
    val stop by icon("stop") { rect(7f, 7f, 10f, 10f, 1.5f, filled = true) }
    val clip by icon("clip") { path("M20 11.5l-8.2 8.1a5 5 0 0 1-7.1-7.1l8.6-8.5a3.4 3.4 0 0 1 4.8 4.8L9.6 17.2a1.7 1.7 0 0 1-2.4-2.4l7.6-7.5") }
    val plug by icon("plug") { path("M9 3v5M15 3v5M6 8h12v3a6 6 0 0 1-12 0zM12 17v4") }
    val sliders by icon("sliders") { path("M4 7h9M17 7h3M4 17h3M11 17h9"); circle(15f, 7f, 2f); circle(9f, 17f, 2f) }
    val search by icon("search") { circle(11f, 11f, 6.5f); path("M20 20l-4-4") }
    val copy by icon("copy") { rect(8f, 8f, 12f, 12f, 2f); path("M16 8V5a1 1 0 0 0-1-1H5a1 1 0 0 0-1 1v10a1 1 0 0 0 1 1h3") }
    val check by icon("check") { path("M5 12.5l4.5 4.5L19 7.5") }
    val redo by icon("redo") { path("M20 12a8 8 0 1 1-2.3-5.7M20 4v4h-4") }
    val edit by icon("edit") { path("M4 20h4L19 9l-4-4L4 16zM14 6l4 4") }
    val left by icon("left") { path("M14.5 6l-6 6 6 6") }
    val right by icon("right") { path("M9.5 6l6 6-6 6") }
    val down by icon("down") { path("M6 9.5l6 6 6-6") }
    val bottom by icon("bottom") { path("M12 5v14M6 13l6 6 6-6") }
    val more by icon("more") { circle(5f, 12f, 1.4f, true); circle(12f, 12f, 1.4f, true); circle(19f, 12f, 1.4f, true) }
    val pin by icon("pin") { path("M9 4h6l-1 6 3.5 3.5h-11L10 10zM12 13.5V20") }
    val trash by icon("trash") { path("M4 7h16M9 7V4h6v3M6 7l1 13h10l1-13") }
    val download by icon("download") { path("M12 4v11M7 10l5 5 5-5M5 20h14") }
    val cloud by icon("cloud") { path("M7 18a5 5 0 1 1 1-9.9A6 6 0 0 1 19.5 10 4 4 0 0 1 18 18z") }
    val chip by icon("chip") { rect(6f, 6f, 12f, 12f, 2f); path("M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4") }
    val eye by icon("eye") { path("M2.5 12S6 5.5 12 5.5 21.5 12 21.5 12 18 18.5 12 18.5 2.5 12 2.5 12z"); circle(12f, 12f, 2.8f) }
    val tool by icon("tool") {
        b.addGroup(translationX = 1.5f, translationY = -1f)
        path("M14.7 6.3a4 4 0 0 0-5.4 5L3.9 16.7a2.4 2.4 0 0 0 3.4 3.4l5.4-5.4a4 4 0 0 0 5-5.4l-2.6 2.6-2.6-.7-.7-2.6z")
        b.clearGroup()
    }
    val key by icon("key") { circle(8f, 15f, 4f); path("M11 12l9-9M17 6l3 3") }
    val user by icon("user") { circle(12f, 8f, 4f); path("M4.5 20a7.5 7.5 0 0 1 15 0") }
    val out by icon("out") { path("M14 4h5v16h-5M4 12h11M11 8l4 4-4 4") }
    val menu by icon("menu") { path("M4 6h16M4 12h16M4 18h10") }
    val file by icon("file") { path("M6 3h8l4 4v14H6zM14 3v4h4") }
    val undo by icon("undo") { path("M9 14L4 9l5-5M4 9h10a6 6 0 0 1 0 12h-3") }
    val star by icon("star") { path("M12 3.5l2.6 5.3 5.9.9-4.3 4.1 1 5.8-5.2-2.7-5.2 2.7 1-5.8L3.5 9.7l5.9-.9z") }
    val link by icon("link") { path("M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1") }
    val ext by icon("ext") { path("M14 4h6v6M20 4l-9 9M18 14v5a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V7a1 1 0 0 1 1-1h5") }
    val power by icon("power") { path("M12 3v8M7 6.5a7.5 7.5 0 1 0 10 0") }
    val warn by icon("warn") { path("M12 4l9 16H3zM12 10v4M12 17h.01") }
    val brain by icon("brain") { path("M8.5 18h7M12 3a7 7 0 0 0-4 12.7V18M12 3a7 7 0 0 1 4 12.7V18M10 21h4") }
    val camera by icon("camera") { path("M4 8h3l1.5-2h7L17 8h3v11H4z"); circle(12f, 13f, 3.5f) }
    val image by icon("image") { rect(4f, 5f, 16f, 14f, 2f); circle(9f, 10f, 1.5f); path("M4 17l5-4 4 3 3-2 4 3") }
    val bell by icon("bell") { path("M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15zM10 20h4") }
    val info by icon("info") { circle(12f, 12f, 8.5f); path("M12 11v5M12 8h.01") }
    val share by icon("share") { path("M12 15V4M8 8l4-4 4 4M5 13v6h14v-6") }
}
