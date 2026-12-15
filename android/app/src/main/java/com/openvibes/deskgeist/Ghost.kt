package com.openvibes.deskgeist

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.openvibes.deskgeist.ui.C
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tan

/** The ghost's states: what the model is doing, said by its face. */
object GhostState {
    const val ASLEEP = "asleep"
    const val WAKING = "waking"
    const val READING = "reading"
    const val THINKING = "thinking"
    const val WRITING = "writing"
    const val TOOL = "tool"
    const val APPROVAL = "approval"
    const val AWAKE = "awake"
    const val ERROR = "error"

    /** A run's state → the face for it (FACE in js/ghost.js). */
    fun forRun(state: String?): String = when (state) {
        "loading" -> WAKING
        "reading" -> READING
        "thinking" -> THINKING
        "writing" -> WRITING
        "tool" -> TOOL
        "approval" -> APPROVAL
        "error" -> ERROR
        else -> AWAKE
    }
}

private const val BODY = "M50 12 C32 12 20 25 20 43 L20 79 C20 86 27 88 31 83 C35 78 40 79 43 84 C47 90 54 90 58 84 C61 79.5 65 79 69 82.5 C75 88 86 88 91 79 C92.5 76 89.5 74.5 87 76 C83 78 80 75 80 69 L80 43 C80 25 68 12 50 12 Z"
private val bodyPath: Path by lazy { PathParser().parsePathString(BODY).toPath() }
private val shutPath: Path by lazy { PathParser().parsePathString("M34 44q6 5.5 12 0M54 44q6 5.5 12 0").toPath() }
private val flatPath: Path by lazy { PathParser().parsePathString("M35 44h10M55 44h10").toPath() }

private val ORIGIN = Offset(55f, 4f + 0.9f * 92f)
private val EYES = Offset(50f, 43f)

/** The body is the model's tint, 42%, mixed into bone. */
fun ghostBody(tint: Color): Color = lerp(C.bone, tint, 0.42f)

private fun animationsOn(scale: Float) = scale > 0f

private fun periodMs(state: String) = when (state) {
    GhostState.ASLEEP -> 4600
    GhostState.WAKING -> 1500
    GhostState.READING -> 1600
    GhostState.THINKING -> 2600
    GhostState.WRITING -> 1100
    GhostState.TOOL -> 1200
    else -> 5600
}

/** A smooth 0 → 1 → 0 curve over one period, like an ease-in-out alternate. */
private fun swing(t: Float) = (1f - kotlin.math.cos(2.0 * PI * t).toFloat()) / 2f

@Composable
fun Ghost(state: String, tint: Color, size: Dp, modifier: Modifier = Modifier, animate: Boolean = true) {
    val context = LocalContext.current
    val on = animate && remember { animationsOn(Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f)) }
    val phase = if (on) rememberInfiniteTransition(label = "ghost").animateFloat(0f, 1f, infiniteRepeatable(tween(periodMs(state), easing = LinearEasing), RepeatMode.Restart), label = state) else null
    val body = ghostBody(tint)
    Canvas(modifier.then(Modifier.size(size, size * 92f / 90f))) {
        val t = phase?.value ?: 0f
        val s = this.size.width / 90f
        withTransform({ scale(s, s, Offset.Zero); translate(-10f, -4f) }) { draw(state, body, t, on) }
    }
}

private fun DrawScope.draw(state: String, body: Color, t: Float, on: Boolean) {
    val s = swing(t)
    var alpha = 1f
    var rotate = 0f
    var dy = 0f
    var skew = 0f
    var scaleX = 1f
    var scaleY = 1f
    var lookX = 0f
    var lookY = 0f
    var eyeScale = 1f
    var eyeScaleY = 1f
    when (state) {
        GhostState.ASLEEP -> { alpha = 0.62f; if (on) { scaleX = 1f + 0.02f * s; scaleY = 1f - 0.035f * s } }
        GhostState.WAKING -> { if (on) { scaleX = 1f + 0.02f * s; scaleY = 1f - 0.035f * s; eyeScaleY = 0.16f + 0.44f * s } else eyeScaleY = 0.5f }
        GhostState.READING -> { lookX = if (on) -5f + 10f * s else 0f; lookY = 3f }
        GhostState.THINKING -> { lookX = 3f; lookY = -7f; if (on) rotate = -2.5f + 5f * s }
        GhostState.WRITING -> { lookX = 5f; lookY = 4f; if (on) dy = -3f * s }
        GhostState.TOOL -> { lookX = 8f; if (on) skew = -5f * s }
        GhostState.APPROVAL -> eyeScale = 1.18f
        GhostState.AWAKE -> if (on) { eyeScaleY = if (t in 0.95f..1f) 1f - 0.92f * (1f - kotlin.math.abs(t - 0.975f) / 0.025f).coerceIn(0f, 1f) else 1f }
    }
    val m = Matrix()
    if (skew != 0f) { m[0, 1] = tan(Math.toRadians(skew.toDouble())).toFloat(); m[0, 3] = -m[0, 1] * ORIGIN.y }
    withTransform({
        translate(0f, dy)
        scale(scaleX, scaleY, ORIGIN)
        rotate(rotate, ORIGIN)
        if (skew != 0f) transform(m)
    }) {
        drawPath(bodyPath, body.copy(alpha = alpha))
        val ink = C.ink.copy(alpha = alpha)
        when (state) {
            GhostState.ASLEEP -> drawPath(shutPath, ink, style = Stroke(3.6f, cap = StrokeCap.Round))
            GhostState.ERROR -> drawPath(flatPath, ink, style = Stroke(3.6f, cap = StrokeCap.Round))
            else -> withTransform({ translate(lookX, lookY) }) {
                withTransform({ scale(eyeScale, eyeScale * eyeScaleY, EYES) }) {
                    for (cx in listOf(40f, 60f)) drawOval(ink, Offset(cx - 5.4f, 43f - 7.6f), Size(10.8f, 15.2f))
                }
            }
        }
    }
}
