package app.s.wear

import android.content.Context
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Sci-fi HUD drawing kit shared by the launch screen and the A2UI catalog:
 * bezel gauge with ticks, glow arcs, grid, bracket panels, the Jarvis core and the holographic body.
 */
internal object HudDraw {
    val Grid = Color(0xFF4FE3FF).copy(alpha = .06f)
    val Line = Color(0xFF4FE3FF).copy(alpha = .35f)

    /** Corner brackets like the v2.6 HUD cards. */
    fun DrawScope.brackets(color: Color, len: Float = 14.dp.toPx(), w: Float = 2.dp.toPx(), inset: Float = 0f) {
        val l = inset; val t = inset; val r = size.width - inset; val b = size.height - inset
        fun seg(a: Offset, c: Offset) = drawLine(color, a, c, w, StrokeCap.Square)
        seg(Offset(l, t), Offset(l + len, t)); seg(Offset(l, t), Offset(l, t + len))
        seg(Offset(r, t), Offset(r - len, t)); seg(Offset(r, t), Offset(r, t + len))
        seg(Offset(l, b), Offset(l + len, b)); seg(Offset(l, b), Offset(l, b - len))
        seg(Offset(r, b), Offset(r - len, b)); seg(Offset(r, b), Offset(r, b - len))
    }

    /** Translucent HUD panel: dark glass, hairline frame, glowing corner brackets, scan lines. */
    fun Modifier.hudPanel(accent: Color = Hud.Cyan, fill: Float = .72f): Modifier = drawBehind {
        val cr = CornerRadius(6.dp.toPx())
        drawRoundRect(Brush.verticalGradient(listOf(Color(0xFF0B2246).copy(alpha = fill), Color(0xFF061226).copy(alpha = fill))), cornerRadius = cr)
        var y = 0f
        while (y < size.height) { drawLine(accent.copy(alpha = .035f), Offset(0f, y), Offset(size.width, y), 1f); y += 3.dp.toPx() }
        drawRoundRect(accent.copy(alpha = .28f), cornerRadius = cr, style = Stroke(1.dp.toPx()))
        brackets(accent.copy(alpha = .35f), w = 5.dp.toPx())
        brackets(accent)
    }

    /** Full-screen HUD backdrop: deep navy, grid, range rings, bezel ticks and two glowing arcs. */
    fun DrawScope.backdrop(sweep: Float, busy: Boolean) {
        val c = center; val r = size.minDimension / 2
        drawRect(Brush.radialGradient(listOf(Color(0xFF0C2450), Color(0xFF061226), Color(0xFF02050C)), c, r * 1.05f))
        val step = 18.dp.toPx()
        var x = c.x % step
        while (x < size.width) { drawLine(HudDraw.Grid, Offset(x, 0f), Offset(x, size.height), 1f); x += step }
        var y = c.y % step
        while (y < size.height) { drawLine(HudDraw.Grid, Offset(0f, y), Offset(size.width, y), 1f); y += step }
        for (k in 1..3) drawCircle(Hud.Cyan.copy(alpha = .05f + .02f * k), r * (.28f + .2f * k), c, style = Stroke(1f))
        // bezel ticks
        for (i in 0 until 120) {
            val a = Math.toRadians(i * 3.0)
            val long = i % 10 == 0
            val r0 = r * (if (long) .90f else .935f); val r1 = r * .965f
            drawLine(Hud.Cyan.copy(alpha = if (long) .55f else .18f), Offset(c.x + r0 * cos(a).toFloat(), c.y + r0 * sin(a).toFloat()), Offset(c.x + r1 * cos(a).toFloat(), c.y + r1 * sin(a).toFloat()), if (long) 2f else 1f)
        }
        val arcR = r * .875f
        val tl = Offset(c.x - arcR, c.y - arcR); val sz = Size(arcR * 2, arcR * 2)
        val sw = 5.dp.toPx()
        drawArc(Hud.Cyan.copy(alpha = .12f), 150f, 240f, false, tl, sz, style = Stroke(sw))
        drawArc(Hud.Cyan.copy(alpha = .25f), 160f, 115f, false, tl, sz, style = Stroke(sw * 2.4f, cap = StrokeCap.Round))
        drawArc(Hud.Cyan, 160f, 115f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        drawArc(Hud.Magenta.copy(alpha = .25f), 20f, 55f, false, tl, sz, style = Stroke(sw * 2.4f, cap = StrokeCap.Round))
        drawArc(Hud.Magenta, 20f, 55f, false, tl, sz, style = Stroke(sw, cap = StrokeCap.Round))
        drawArc(Hud.Cyan.copy(alpha = .5f), 300f, 30f, false, tl, sz, style = Stroke(1.5f))
        // radar sweep
        rotate(sweep, c) {
            drawArc(Brush.sweepGradient(listOf(Color.Transparent, Hud.Cyan.copy(alpha = if (busy) .16f else .07f), Color.Transparent), c), 0f, 50f, true, Offset(c.x - r * .86f, c.y - r * .86f), Size(r * 1.72f, r * 1.72f))
        }
    }

    /** The Jarvis core: a point of light inside rotating segmented rings. */
    fun DrawScope.core(r: Float, pulse: Float, spin: Float, mood: Mood) {
        val c = center
        val halo = when (mood) { Mood.Thinking -> Hud.Magenta; Mood.Listening -> Color(0xFF7DFFB0); else -> Hud.Cyan }
        val k = .6f + .4f * pulse
        drawCircle(Brush.radialGradient(listOf(halo.copy(alpha = .38f * k), halo.copy(alpha = .08f), Color.Transparent), c, r), r, c)
        // ring 1: tick ring
        for (i in 0 until 72) {
            val a = Math.toRadians(i * 5.0 + spin * .25)
            val r0 = r * (if (i % 6 == 0) .78f else .82f); val r1 = r * .86f
            drawLine(halo.copy(alpha = if (i % 6 == 0) .8f else .3f), Offset(c.x + r0 * cos(a).toFloat(), c.y + r0 * sin(a).toFloat()), Offset(c.x + r1 * cos(a).toFloat(), c.y + r1 * sin(a).toFloat()), 1.5f)
        }
        // ring 2: three arc segments, counter-rotating
        val r2 = r * .66f
        rotate(-spin, c) {
            for (j in 0 until 3) drawArc(halo.copy(alpha = .9f), j * 120f, 78f, false, Offset(c.x - r2, c.y - r2), Size(r2 * 2, r2 * 2), style = Stroke(3.dp.toPx(), cap = StrokeCap.Round))
        }
        // ring 3: dashed ring
        val r3 = r * .5f
        rotate(spin * 1.6f, c) {
            drawCircle(halo.copy(alpha = .55f), r3, c, style = Stroke(1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))))
        }
        drawCircle(halo.copy(alpha = .25f), r * .38f, c, style = Stroke(1f))
        // the light
        val lr = r * (.2f + .05f * pulse)
        drawCircle(Brush.radialGradient(listOf(Color.White, halo.copy(alpha = .9f), halo.copy(alpha = 0f)), c, lr * 1.6f), lr * 1.6f, c, blendMode = BlendMode.Plus)
        drawCircle(Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = .0f)), c, lr * .55f), lr * .55f, c)
        // crosshair notches
        for (q in 0 until 4) rotate(q * 90f, c) { drawLine(halo.copy(alpha = .7f), Offset(c.x, c.y - r * .95f), Offset(c.x, c.y - r * .88f), 2f) }
    }
}

/** Animated HUD backdrop (bezel, grid, sweep). */
@Composable
internal fun HudBackdrop(busy: Boolean, modifier: Modifier) {
    val inf = rememberInfiniteTransition(label = "backdrop")
    val sweep by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(if (busy) 2600 else 7000, easing = LinearEasing)), label = "sweep")
    Canvas(modifier) { with(HudDraw) { backdrop(sweep, busy) } }
}

/** Holographic MakeHuman body (CC0, assets/body_mh.bin) drawn as a glowing wireframe with a scan band. */
internal object HoloMesh {
    @Volatile private var cached: RenderMesh? = null
    fun get(ctx: Context): RenderMesh? = cached ?: runCatching { ctx.assets.open("body_mh.bin").use { RenderMesh(it) } }.getOrNull()?.also { cached = it }
}

@Composable
internal fun HoloBody(layer: Int, modifier: Modifier, turn: Float = 20f) {
    val ctx = LocalContext.current
    val mesh = remember { HoloMesh.get(ctx) }
    val color = when (layer) { 1 -> Color(0xFFFF4D7A); 2 -> Color(0xFFD06BFF); 3 -> Color(0xFF5CF2C8); 4 -> Color(0xFFA98BFF); else -> Hud.Cyan }
    val inf = rememberInfiniteTransition(label = "holo")
    val scan by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(2600, easing = LinearEasing), RepeatMode.Restart), label = "scan")
    val spin by inf.animateFloat(-25f, 25f, infiniteRepeatable(tween(9000), RepeatMode.Reverse), label = "spin")
    Box(modifier.drawBehind {
        val c = center
        // floor rings
        val fy = size.height * .94f
        for (k in 1..3) drawOval(color.copy(alpha = .35f / k), Offset(c.x - size.width * .14f * k, fy - size.height * .018f * k), Size(size.width * .28f * k, size.height * .036f * k), style = Stroke(1.5f))
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .22f), Color.Transparent), Offset(c.x, size.height * .45f), size.height * .5f), size.height * .5f, Offset(c.x, size.height * .45f))
        val m = mesh ?: return@drawBehind
        val v = m.vertex
        var minY = Float.MAX_VALUE; var maxY = -Float.MAX_VALUE
        for (i in 0 until m.vertices) { val y = v[i * RenderMesh.STRIDE + 1]; if (y < minY) minY = y; if (y > maxY) maxY = y }
        val h = maxY - minY
        val scale = size.height * .86f / h
        val a = Math.toRadians((turn + spin).toDouble()); val ca = cos(a).toFloat(); val sa = sin(a).toFloat()
        val px = FloatArray(m.vertices); val py = FloatArray(m.vertices); val pz = FloatArray(m.vertices)
        for (i in 0 until m.vertices) {
            val k = i * RenderMesh.STRIDE
            val x = v[k]; val y = v[k + 1]; val z = v[k + 2]
            val xr = x * ca + z * sa; val zr = -x * sa + z * ca
            px[i] = c.x - xr * scale; py[i] = size.height * .9f - (y - minY) * scale; pz[i] = zr
        }
        val scanY = size.height * .9f - scan * h * scale
        val back = ArrayList<Offset>(m.edge.size); val front = ArrayList<Offset>(m.edge.size); val hot = ArrayList<Offset>()
        var e = 0
        while (e < m.edge.size) {
            val i = m.edge[e].toInt() and 0xffff; val j = m.edge[e + 1].toInt() and 0xffff
            val p = Offset(px[i], py[i]); val q = Offset(px[j], py[j])
            val list = if (Math.abs((py[i] + py[j]) / 2 - scanY) < 5.dp.toPx()) hot else if (pz[i] + pz[j] > 0) front else back
            list.add(p); list.add(q)
            e += 2
        }
        drawPoints(back, PointMode.Lines, color.copy(alpha = .10f), 1f)
        drawPoints(front, PointMode.Lines, color.copy(alpha = .10f), 4f)
        drawPoints(front, PointMode.Lines, color.copy(alpha = .42f), .8f)
        drawPoints(hot, PointMode.Lines, Color.White, 1.6f)
        drawLine(Brush.horizontalGradient(listOf(Color.Transparent, color, Color.Transparent)), Offset(c.x - size.width * .32f, scanY), Offset(c.x + size.width * .32f, scanY), 1.5f)
        // vertex glints
        val glint = ArrayList<Offset>()
        for (i in 0 until m.vertices step 37) if (pz[i] > 0) glint.add(Offset(px[i], py[i]))
        drawPoints(glint, PointMode.Points, Color.White.copy(alpha = .55f), 1.8f, cap = StrokeCap.Round)
    })
}

internal fun minDim(a: Float, b: Float) = min(a, b)
