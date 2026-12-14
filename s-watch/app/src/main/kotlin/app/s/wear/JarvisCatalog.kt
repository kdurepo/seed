package app.s.wear

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.a2ui.compose.runtime.A2uiComponentProperties
import androidx.a2ui.compose.runtime.A2uiComponentScope
import androidx.a2ui.compose.runtime.A2uiProperty
import androidx.a2ui.compose.ui.A2uiCatalog
import androidx.a2ui.compose.ui.A2uiComponent
import androidx.a2ui.compose.ui.catalog.A2uiBasicCatalogV1
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.a2ui.catalog.materialA2uiBasicCatalogV1
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.a2ui.compose.runtime.A2uiComponentState
import androidx.a2ui.compose.runtime.observeA2uiComponentState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/** HUD palette, read from res/values/colors.xml (call [init] before drawing). */
object Hud {
    var Navy = Color.Unspecified; var Panel = Color.Unspecified; var PanelHi = Color.Unspecified; var Glass = Color.Unspecified
    var BgCenter = Color.Unspecified; var BgEdge = Color.Unspecified
    var Cyan = Color.Unspecified; var Magenta = Color.Unspecified; var Green = Color.Unspecified; var Amber = Color.Unspecified
    var Text = Color.Unspecified; var Dim = Color.Unspecified; var White = Color.Unspecified
    var Layers: List<Color> = emptyList()
    fun hex(c: Color): String = String.format("#%06X", c.toArgb() and 0xFFFFFF)

    @JvmStatic fun init(ctx: Context) {
        fun c(id: Int) = Color(ctx.getColor(id))
        Navy = c(R.color.hud_navy); Panel = c(R.color.hud_panel); PanelHi = c(R.color.hud_panel_hi); Glass = c(R.color.hud_glass)
        BgCenter = c(R.color.hud_bg_center); BgEdge = c(R.color.hud_bg_edge)
        Cyan = c(R.color.hud_cyan); Magenta = c(R.color.hud_magenta); Green = c(R.color.hud_green); Amber = c(R.color.hud_amber)
        Text = c(R.color.hud_text); Dim = c(R.color.hud_dim); White = c(R.color.hud_white)
        Layers = listOf(c(R.color.layer_body), c(R.color.layer_electric), c(R.color.layer_pulse), c(R.color.layer_confidence), c(R.color.layer_pinn))
    }

    fun layer(i: Int): Color = Layers.getOrElse(i) { Cyan }
    fun tone(name: String?): Color = when (name) { "magenta" -> Magenta; "green" -> Green; "amber" -> Amber; else -> Cyan }
}

/**
 * The component catalog Jarvis can draw with: the A2UI basic catalog (Material 3 renderer, Apache-2.0)
 * plus two watch components, Chart and Body3D. Catalog id s://jarvis/catalog/v1.
 */
internal object JarvisCatalog {
    const val ID = "s://jarvis/catalog/v1"

    fun create(context: Context): List<A2uiCatalog> {
        NetImage.userAgent = context.getString(R.string.web_user_agent)
        val basic = materialA2uiBasicCatalogV1(
            image = NetImage,
            video = LinkMedia,
            audioPlayer = LinkAudio,
            functions = A2uiBasicCatalogV1.Functions(context),
            text = HudText,
            card = HudCard,
            button = HudButton,
            divider = HudDivider,
            row = HudRow,
        )
        val jarvis = A2uiCatalog(
            catalogId = ID,
            components = basic.components + listOf(ChartComponent, GaugeComponent, StatComponent, Body3DComponent, Map3DComponent),
            functions = basic.functions.toList(),
            themeSchema = basic.themeSchema,
            title = context.getString(R.string.catalog_title),
            description = context.getString(R.string.catalog_description),
        )
        return listOf(jarvis, basic)
    }
}

/** https images (and data: URIs) decoded off the main thread. */
internal object NetImage : A2uiBasicCatalogV1.Image {
    @Volatile var userAgent = ""
    @Composable
    override fun A2uiComponentScope.TypedContent(
        url: String,
        description: String?,
        fit: A2uiBasicCatalogV1.Image.Fit,
        variant: A2uiBasicCatalogV1.Image.Variant,
        accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?,
        modifier: Modifier,
    ) {
        var bmp by remember(url) { mutableStateOf<Bitmap?>(null) }
        LaunchedEffect(url) { bmp = withContext(Dispatchers.IO) { loadBitmap(url) } }
        val h = when (variant) {
            A2uiBasicCatalogV1.Image.Variant.Icon -> 24.dp
            A2uiBasicCatalogV1.Image.Variant.Avatar -> 40.dp
            A2uiBasicCatalogV1.Image.Variant.SmallFeature -> 64.dp
            else -> 110.dp
        }
        val b = bmp
        if (b == null) {
            Box(modifier.fillMaxWidth().height(h).background(Hud.Panel, RoundedCornerShape(10.dp)))
        } else {
            Image(
                bitmap = b.asImageBitmap(),
                contentDescription = description,
                contentScale = if (fit == A2uiBasicCatalogV1.Image.Fit.Cover) ContentScale.Crop else ContentScale.Fit,
                modifier = modifier.fillMaxWidth().height(h),
            )
        }
    }

    fun loadBitmap(url: String): Bitmap? = try {
        if (url.startsWith("data:image/") && url.contains(";base64,")) {
            val bytes = android.util.Base64.decode(url.substringAfter(";base64,"), 0)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        } else if (url.startsWith("https://")) {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = 8000; c.readTimeout = 12000
            c.setRequestProperty("User-Agent", userAgent)
            try {
                val bytes = c.inputStream.use { it.readBytes() }
                val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
                var s = 1
                while (o.outWidth / s > 600) s *= 2
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = s })
            } finally { c.disconnect() }
        } else null
    } catch (e: Exception) { null }
}

@Composable
private fun LinkButton(label: String, url: String, modifier: Modifier) {
    val ctx = LocalContext.current
    Text(
        label,
        color = Hud.Cyan,
        modifier = modifier
            .border(1.dp, Hud.Cyan.copy(alpha = .6f), RoundedCornerShape(16.dp))
            .clickable { runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

/** Watches have no inline video player; the link opens the system player. */
internal object LinkMedia : A2uiBasicCatalogV1.Video {
    @Composable
    override fun A2uiComponentScope.TypedContent(url: String, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) =
        LinkButton(LocalContext.current.getString(R.string.memory_play), url, modifier)
}

internal object LinkAudio : A2uiBasicCatalogV1.AudioPlayer {
    @Composable
    override fun A2uiComponentScope.TypedContent(url: String, description: String?, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) =
        LinkButton(LocalContext.current.getString(R.string.memory_audio, description ?: ""), url, modifier)
}

private fun numbers(raw: Any?): List<Float> = (raw as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() ?: it?.toString()?.toFloatOrNull() } ?: emptyList()

/** Line or bar chart with axis range, optional second series and a shaded normal band. */
internal object ChartComponent : A2uiComponent {
    val Values = A2uiProperty.dynamicAny(key = "values", required = true, description = "Numbers to plot, a literal array or a data binding {\"path\":\"/series\"}.")
    val Values2 = A2uiProperty.dynamicAny(key = "values2", description = "Optional second series drawn in magenta.")
    val Title = A2uiProperty.dynamicString(key = "title", description = "Chart title.")
    val Unit = A2uiProperty.string(key = "unit", description = "Unit of the values.")
    val Kind = A2uiProperty.string(key = "kind", description = "line (default) or bar.")
    val Min = A2uiProperty.dynamicNumber(key = "min", description = "Fixed axis minimum.")
    val Max = A2uiProperty.dynamicNumber(key = "max", description = "Fixed axis maximum.")
    val Band = A2uiProperty.dynamicAny(key = "band", description = "[low, high] normal range shaded behind the data.")
    val XLabel = A2uiProperty.dynamicString(key = "xLabel", description = "Caption under the x axis, e.g. time span.")

    override val name = "Chart"
    override val description = "Line or bar chart of a numeric series with axis range, optional second series and normal band, sized for a watch."
    override val properties: List<A2uiProperty<*>> = listOf(Values, Values2, Title, Unit, Kind, Min, Max, Band, XLabel)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        ChartView(
            numbers(properties.bind(Values)), numbers(properties.bind(Values2)), properties.bind(Title), properties[Unit] ?: "",
            properties[Kind] == "bar", properties.bind(Min)?.toFloat(), properties.bind(Max)?.toFloat(),
            numbers(properties.bind(Band)).takeIf { it.size == 2 }, properties.bind(XLabel), modifier,
        )
    }
}

@Composable
internal fun ChartView(
    values: List<Float>, values2: List<Float>, title: String?, unit: String, bar: Boolean,
    fixedMin: Float?, fixedMax: Float?, band: List<Float>?, xLabel: String?, modifier: Modifier = Modifier,
) {
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            if (!title.isNullOrBlank()) Text(title, color = Hud.Cyan, fontSize = 10.sp, letterSpacing = .5.sp, lineHeight = 12.sp, maxLines = 2, modifier = Modifier.weight(1f))
            values.lastOrNull()?.let { Text((fmt(it) + " " + unit).trim(), color = Hud.White, fontSize = 13.sp) }
        }
        val all = values + values2 + (band ?: emptyList())
        val lo = fixedMin ?: (all.minOrNull() ?: 0f).let { if (bar) minOf(it, 0f) else it }
        val hi = fixedMax ?: (all.maxOrNull() ?: 1f)
        val span = if (hi - lo < 1e-9f) 1f else hi - lo
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            Column(Modifier.height(64.dp).padding(end = 4.dp), verticalArrangement = Arrangement.SpaceBetween) {
                Text(fmt(hi), color = Hud.Dim, fontSize = 8.sp)
                Text(fmt(lo), color = Hud.Dim, fontSize = 8.sp)
            }
            Canvas(Modifier.weight(1f).height(64.dp)) {
                fun yOf(v: Float) = size.height - (v - lo) / span * size.height
                val gx = size.width / 8
                for (g in 0..8) drawLine(Hud.Cyan.copy(alpha = .07f), Offset(g * gx, 0f), Offset(g * gx, size.height))
                for (g in 0..3) { val y = size.height * g / 3f; drawLine(Hud.Cyan.copy(alpha = if (g == 3) .35f else .08f), Offset(0f, y), Offset(size.width, y)) }
                band?.let { b -> val t = yOf(maxOf(b[0], b[1])); val btm = yOf(minOf(b[0], b[1])); drawRect(Hud.Green.copy(alpha = .10f), Offset(0f, t), androidx.compose.ui.geometry.Size(size.width, btm - t)); drawLine(Hud.Green.copy(alpha = .4f), Offset(0f, t), Offset(size.width, t)); drawLine(Hud.Green.copy(alpha = .4f), Offset(0f, btm), Offset(size.width, btm)) }
                if (values.isEmpty()) return@Canvas
                if (bar) {
                    val w = size.width / values.size
                    values.forEachIndexed { i, v ->
                        val top = yOf(v); val base = yOf(maxOf(lo, 0f).coerceAtMost(hi))
                        val l = i * w + w * .18f
                        drawRect(Brush.verticalGradient(listOf(Hud.Cyan, Hud.Cyan.copy(alpha = .15f)), top, base), Offset(l, minOf(top, base)), androidx.compose.ui.geometry.Size(w * .64f, Math.abs(base - top)))
                        drawLine(Hud.White, Offset(l, top), Offset(l + w * .64f, top), 2f)
                    }
                } else {
                    fun series(vs: List<Float>, color: Color, fill: Boolean) {
                        if (vs.isEmpty()) return
                        val pts = vs.mapIndexed { i, v -> Offset(if (vs.size == 1) size.width / 2 else size.width * i / (vs.size - 1), yOf(v)) }
                        val line = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                        if (fill) drawPath(Path().apply { addPath(line); lineTo(pts.last().x, size.height); lineTo(pts.first().x, size.height); close() }, Brush.verticalGradient(listOf(color.copy(alpha = .28f), Color.Transparent)))
                        drawPath(line, color.copy(alpha = .3f), style = Stroke(width = 8f))
                        drawPath(line, color, style = Stroke(width = 2.5f))
                        drawCircle(color.copy(alpha = .4f), 9f, pts.last())
                        drawCircle(Hud.White, 4f, pts.last())
                    }
                    series(values2, Hud.Magenta, false)
                    series(values, Hud.Cyan, true)
                }
            }
        }
        if (!xLabel.isNullOrBlank()) Text(xLabel, color = Hud.Dim, fontSize = 9.sp, modifier = Modifier.align(Alignment.End))
    }
}

/** Ring gauge for one value in a range. */
internal object GaugeComponent : A2uiComponent {
    val Label = A2uiProperty.dynamicString(key = "label", description = "What is measured.")
    val Value = A2uiProperty.dynamicNumber(key = "value", required = true, description = "Current value.")
    val Min = A2uiProperty.dynamicNumber(key = "min", description = "Range start (default 0).")
    val Max = A2uiProperty.dynamicNumber(key = "max", description = "Range end (default 100).")
    val Unit = A2uiProperty.string(key = "unit", description = "Unit.")
    val Tone = A2uiProperty.string(key = "tone", description = "cyan, magenta, green or amber.")
    override val name = "Gauge"
    override val description = "Ring gauge for a single value within a range."
    override val properties: List<A2uiProperty<*>> = listOf(Label, Value, Min, Max, Unit, Tone)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val v = properties.bind(Value)?.toFloat() ?: return
        val lo = properties.bind(Min)?.toFloat() ?: 0f; val hi = properties.bind(Max)?.toFloat() ?: 100f
        val frac = ((v - lo) / (hi - lo).let { if (it == 0f) 1f else it }).coerceIn(0f, 1f)
        val color = Hud.tone(properties[Tone])
        androidx.compose.foundation.layout.BoxWithConstraints(modifier.size(84.dp), contentAlignment = Alignment.Center) {
            // text scales with the ring actually given (a Row next to a Stat can squeeze it)
            val ring = minOf(maxWidth, maxHeight).value
            Canvas(Modifier.fillMaxSize()) {
                val sw = 5.dp.toPx(); val r = size.minDimension / 2 - sw * 1.6f
                val tl = Offset(center.x - r, center.y - r); val sz = androidx.compose.ui.geometry.Size(r * 2, r * 2)
                for (t in 0..30) { val a = Math.toRadians(135.0 + t * 9.0); val r0 = r + sw * .9f; val r1 = r + sw * 1.4f
                    drawLine(color.copy(alpha = if (t <= frac * 30) .8f else .2f), Offset(center.x + r0 * kotlin.math.cos(a).toFloat(), center.y + r0 * kotlin.math.sin(a).toFloat()), Offset(center.x + r1 * kotlin.math.cos(a).toFloat(), center.y + r1 * kotlin.math.sin(a).toFloat()), 1.5f) }
                drawArc(color.copy(alpha = .15f), 135f, 270f, false, tl, sz, style = Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                drawArc(color.copy(alpha = .3f), 135f, 270f * frac, false, tl, sz, style = Stroke(sw * 2f, cap = androidx.compose.ui.graphics.StrokeCap.Round))
                drawArc(color, 135f, 270f * frac, false, tl, sz, style = Stroke(sw, cap = androidx.compose.ui.graphics.StrokeCap.Round))
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val t = fmt(v) + (properties[Unit] ?: "")
                val fit = ring * 0.5f / maxOf(3, t.length) * 1.7f
                Text(t, color = Hud.White, fontSize = minOf(18f, fit).sp, fontWeight = FontWeight.Light, maxLines = 1, softWrap = false)
                properties.bind(Label)?.let { Text(it, color = Hud.Dim, fontSize = minOf(9f, ring / 9f).sp, maxLines = 1) }
            }
        }
    }
}

/** Big numeric readout with label, unit and trend arrow. */
internal object StatComponent : A2uiComponent {
    val Label = A2uiProperty.dynamicString(key = "label", description = "What is measured.")
    val Value = A2uiProperty.dynamicString(key = "value", required = true, description = "Value text or binding.")
    val Unit = A2uiProperty.string(key = "unit", description = "Unit.")
    val Trend = A2uiProperty.string(key = "trend", description = "up, down or flat.")
    val Tone = A2uiProperty.string(key = "tone", description = "cyan, magenta, green or amber.")
    override val name = "Stat"
    override val description = "Large numeric readout with label, unit and optional trend."
    override val properties: List<A2uiProperty<*>> = listOf(Label, Value, Unit, Trend, Tone)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val v = properties.bind(Value) ?: return
        val color = Hud.tone(properties[Tone])
        Column(modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.Bottom) {
                // shrink long readouts so two fit side by side on a 1.2" round screen
                val size = when { v.length <= 3 -> 28.sp; v.length <= 5 -> 23.sp; v.length <= 8 -> 18.sp; else -> 14.sp }
                Text(v, color = Hud.White, fontSize = size, fontWeight = FontWeight.Light, lineHeight = size * 1.08f, maxLines = 1, softWrap = false)
                properties[Unit]?.let { Text(it, color = color, fontSize = 10.sp, maxLines = 1, softWrap = false, modifier = Modifier.padding(start = 2.dp, bottom = 3.dp)) }
                when (properties[Trend]) {
                    "up" -> TrendArrow(true, color); "down" -> TrendArrow(false, color); else -> {}
                }
            }
            Box(Modifier.width(36.dp).height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, color, Color.Transparent))))
            properties.bind(Label)?.let { Text(it, color = Hud.Dim, fontSize = 10.sp, maxLines = 1, modifier = Modifier.padding(top = 2.dp)) }
        }
    }
}

@Composable
private fun TrendArrow(up: Boolean, color: Color) {
    Canvas(Modifier.padding(start = 4.dp, bottom = 8.dp).size(9.dp)) {
        val p = Path().apply { if (up) { moveTo(size.width / 2, 0f); lineTo(size.width, size.height); lineTo(0f, size.height) } else { moveTo(0f, 0f); lineTo(size.width, 0f); lineTo(size.width / 2, size.height) }; close() }
        drawPath(p, color)
    }
}

internal fun fmt(v: Float): String {
    val a = Math.abs(v)
    val s = when { a >= 100 -> String.format(Locale.ROOT, "%.0f", v); a >= 10 -> String.format(Locale.ROOT, "%.1f", v); a >= 1 -> String.format(Locale.ROOT, "%.2f", v); else -> String.format(Locale.ROOT, "%.3f", v) }
    return if (s.contains('.')) s.trimEnd('0').trimEnd('.') else s
}

/** Entry to the live 3D body HUD (measured ECG/PPG/IMU, whole-body reconstruction). */
internal object Body3DComponent : A2uiComponent {
    val Layer = A2uiProperty.number(key = "layer", description = "0 body, 1 electric, 2 pulse, 3 confidence, 4 PINN.")
    val Label = A2uiProperty.string(key = "label", description = "Caption under the body.")

    override val name = "Body3D"
    override val description = "Live holographic 3D body; tapping opens the full-screen body HUD on the given layer."
    override val properties: List<A2uiProperty<*>> = listOf(Layer, Label)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val ctx = LocalContext.current
        val layer = (properties[Layer] as? Number)?.toInt() ?: 0
        val label = properties[Label] ?: ctx.getString(R.string.memory_open_body)
        Box(modifier.fillMaxWidth().height(170.dp).clickable { MemoryActivity.openBody(ctx, layer) }, contentAlignment = Alignment.BottomCenter) {
            HoloBody(layer, Modifier.fillMaxWidth().height(170.dp))
            Text(label.uppercase(), color = Hud.Cyan, fontSize = 10.sp, letterSpacing = 2.sp, modifier = Modifier.padding(bottom = 2.dp))
        }
    }
}

// ---------- HUD-themed basic components ----------

/** Card = HUD glass panel with bracket corners. */
internal object HudCard : A2uiBasicCatalogV1.Card {
    @Composable
    override fun A2uiComponentScope.TypedContent(childId: String, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
        val st = observeA2uiComponentState(childId)
        Box(with(HudDraw) { modifier.fillMaxWidth().hudPanel() }.padding(horizontal = 12.dp, vertical = 10.dp)) {
            if (st is A2uiComponentState.Success) androidx.a2ui.compose.ui.A2uiComponent(component = st.component, modifier = Modifier.fillMaxWidth())
        }
    }
}

/** Button = glowing HUD capsule. */
internal object HudButton : A2uiBasicCatalogV1.Button {
    @Composable
    override fun A2uiComponentScope.TypedContent(
        childId: String, variant: A2uiBasicCatalogV1.Button.Variant, action: Map<String, Any?>,
        accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, checks: List<A2uiBasicCatalogV1.CheckRule>, modifier: Modifier,
    ) {
        val st = observeA2uiComponentState(childId)
        val enabled = checks.none { !it.condition }
        val primary = variant == A2uiBasicCatalogV1.Button.Variant.Primary
        val shape = RoundedCornerShape(50)
        Box(
            modifier
                .padding(vertical = 4.dp)
                .drawBehind {
                    val cr = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
                    if (variant != A2uiBasicCatalogV1.Button.Variant.Borderless) {
                        drawRoundRect(Hud.Cyan.copy(alpha = if (primary) .30f else .08f), cornerRadius = cr)
                        drawRoundRect(Hud.Cyan.copy(alpha = .25f), cornerRadius = cr, style = Stroke(6f))
                        drawRoundRect(Hud.Cyan.copy(alpha = if (enabled) 1f else .35f), cornerRadius = cr, style = Stroke(2f))
                    } else drawRoundRect(Hud.Cyan.copy(alpha = if (enabled) .35f else .15f), cornerRadius = cr, style = Stroke(1.5f))
                }
                .clip(shape)
                .clickable(enabled = enabled) { dispatchAction(action) }
                .padding(horizontal = 18.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            if (st is A2uiComponentState.Success) androidx.a2ui.compose.ui.A2uiComponent(component = st.component)
        }
    }
}

/** Text: h5 is the cyan HUD label, h1-h4 are white readouts, caption is dim. */
internal object HudText : A2uiBasicCatalogV1.Text {
    @Composable
    override fun A2uiComponentScope.TypedContent(text: String, variant: A2uiBasicCatalogV1.Text.Variant, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
        when (variant) {
            A2uiBasicCatalogV1.Text.Variant.H1 -> Text(text, modifier, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Light, lineHeight = 38.sp)
            A2uiBasicCatalogV1.Text.Variant.H2 -> Text(text, modifier, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Light, lineHeight = 32.sp)
            A2uiBasicCatalogV1.Text.Variant.H3 -> Text(text, modifier, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Normal, lineHeight = 26.sp)
            A2uiBasicCatalogV1.Text.Variant.H4 -> Text(text, modifier, color = Hud.Text, fontSize = 17.sp, lineHeight = 21.sp)
            A2uiBasicCatalogV1.Text.Variant.H5 -> Row(modifier, verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(6.dp).background(Hud.Cyan, androidx.compose.foundation.shape.CircleShape))
                Text(text, color = Hud.Cyan, fontSize = 13.sp, letterSpacing = 1.5.sp, modifier = Modifier.padding(start = 6.dp))
            }
            A2uiBasicCatalogV1.Text.Variant.Caption -> Text(text, modifier, color = Hud.Dim, fontSize = 11.sp, letterSpacing = .5.sp, lineHeight = 14.sp)
            else -> Text(text, modifier, color = Hud.Text, fontSize = 13.sp, lineHeight = 17.sp)
        }
    }
}

/** Divider = fading cyan hairline with a centre notch. */
internal object HudDivider : A2uiBasicCatalogV1.Divider {
    @Composable
    override fun A2uiComponentScope.TypedContent(axis: A2uiBasicCatalogV1.Divider.Axis, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) {
        Canvas(modifier.fillMaxWidth().height(9.dp)) {
            val y = size.height / 2
            drawLine(Brush.horizontalGradient(listOf(Color.Transparent, Hud.Cyan.copy(alpha = .6f), Color.Transparent)), Offset(0f, y), Offset(size.width, y), 1.5f)
            drawRect(Hud.Cyan, Offset(size.width / 2 - 6f, y - 2f), androidx.compose.ui.geometry.Size(12f, 4f))
        }
    }
}

/** Row spans the panel width so justify (spaceAround, spaceBetween) has room on a small screen. */
internal object HudRow : A2uiBasicCatalogV1.Row by androidx.compose.material3.a2ui.catalog.MaterialA2uiBasicCatalogV1Defaults.row {
    private val base = androidx.compose.material3.a2ui.catalog.MaterialA2uiBasicCatalogV1Defaults.row
    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        with(base) { Content(properties, modifier.fillMaxWidth()) }
    }
}

/**
 * Live map with optional 3D buildings: MapLibre Native (BSD-2). The app holds no map addresses: Jarvis passes the
 * raster tile template it found (satellite, terrain, weather radar...) and, if it found one, a vector source with heights.
 */
internal object Map3DComponent : A2uiComponent {
    val Tiles = A2uiProperty.string(key = "tiles", description = "https raster tile URL template with {z} {x} {y}, found at run time (any imagery or map).")
    val TileSize = A2uiProperty.number(key = "tileSize", description = "256 (default) or 512.")
    val Attribution = A2uiProperty.string(key = "attribution", description = "Credit line the source requires.")
    val Buildings = A2uiProperty.string(key = "buildings", description = "Optional https vector source (TileJSON URL or template) with building footprints for 3D.")
    val Layer = A2uiProperty.string(key = "buildingLayer", description = "source-layer of the buildings.")
    val Height = A2uiProperty.string(key = "heightProperty", description = "feature property with height in metres.")
    val Base = A2uiProperty.string(key = "baseProperty", description = "feature property with base height, optional.")
    val Lat = A2uiProperty.number(key = "lat", description = "Latitude of the centre.")
    val Lon = A2uiProperty.number(key = "lon", description = "Longitude of the centre.")
    val Zoom = A2uiProperty.number(key = "zoom", description = "0 to 20.")
    val Pitch = A2uiProperty.number(key = "pitch", description = "Tilt 0-60 degrees.")
    val Bearing = A2uiProperty.number(key = "bearing", description = "Rotation in degrees.")
    val Label = A2uiProperty.string(key = "label", description = "Short caption over the map.")

    override val name = "Map3D"
    override val description = "Live, touchable map from tile sources you found, centred on lat/lon with a pin; tilt it and add building heights for 3D."
    override val properties: List<A2uiProperty<*>> = listOf(Tiles, TileSize, Attribution, Buildings, Layer, Height, Base, Lat, Lon, Zoom, Pitch, Bearing, Label)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val tiles = properties[Tiles] ?: return
        val lat = (properties[Lat] as? Number)?.toDouble() ?: return
        val lon = (properties[Lon] as? Number)?.toDouble() ?: return
        val style = runCatching {
            app.s.wear.memory.MapStyle.build(tiles, (properties[TileSize] as? Number)?.toInt() ?: 256, properties[Attribution],
                properties[Buildings], properties[Layer], properties[Height], properties[Base], Hud.hex(Hud.Cyan), Hud.hex(Hud.Navy))
        }.getOrNull() ?: return
        val zoom = (properties[Zoom] as? Number)?.toDouble() ?: 16.0
        val pitch = (properties[Pitch] as? Number)?.toDouble() ?: 0.0
        val bearing = (properties[Bearing] as? Number)?.toDouble() ?: 0.0
        val label = properties[Label]
        val credit = properties[Attribution]
        Box(modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(26.dp))) {
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { c ->
                    GeoMap.init(c)
                    org.maplibre.android.maps.MapView(c).apply {
                        onCreate(null); onStart(); onResume()
                        getMapAsync { map ->
                            map.uiSettings.isAttributionEnabled = false
                            map.uiSettings.isLogoEnabled = false
                            map.uiSettings.isCompassEnabled = false
                            map.setStyle(org.maplibre.android.maps.Style.Builder().fromJson(style)) { st -> GeoMap.pin(st, lat, lon) }
                            map.cameraPosition = org.maplibre.android.camera.CameraPosition.Builder()
                                .target(org.maplibre.android.geometry.LatLng(lat, lon)).zoom(zoom).tilt(pitch).bearing(bearing).build()
                        }
                    }
                },
                onRelease = { v -> v.onPause(); v.onStop(); v.onDestroy() },
                modifier = Modifier.fillMaxSize(),
            )
            if (label != null) Text(label, color = Hud.Text, fontSize = 9.sp, modifier = Modifier.align(Alignment.TopCenter).padding(top = 8.dp)
                .clip(RoundedCornerShape(50)).background(Hud.Navy.copy(alpha = .82f)).padding(horizontal = 10.dp, vertical = 3.dp))
            if (!credit.isNullOrEmpty()) Text(credit, color = Hud.Dim, fontSize = 6.sp, maxLines = 1, modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 4.dp))
        }
    }
}

/** Shared MapLibre setup: one init, the centre pin, and off-screen renders for image analysis. */
internal object GeoMap {
    @Volatile private var ready = false
    fun init(c: Context) { if (!ready) { org.maplibre.android.MapLibre.getInstance(c.applicationContext); ready = true } }

    fun pin(st: org.maplibre.android.maps.Style, lat: Double, lon: Double) {
        val src = org.maplibre.android.style.sources.GeoJsonSource("pin", org.maplibre.geojson.Point.fromLngLat(lon, lat))
        st.addSource(src)
        st.addLayer(org.maplibre.android.style.layers.CircleLayer("pin-halo", "pin").withProperties(
            org.maplibre.android.style.layers.PropertyFactory.circleRadius(14f),
            org.maplibre.android.style.layers.PropertyFactory.circleColor(Hud.hex(Hud.Cyan)),
            org.maplibre.android.style.layers.PropertyFactory.circleOpacity(.25f)))
        st.addLayer(org.maplibre.android.style.layers.CircleLayer("pin-dot", "pin").withProperties(
            org.maplibre.android.style.layers.PropertyFactory.circleRadius(5f),
            org.maplibre.android.style.layers.PropertyFactory.circleColor(Hud.hex(Hud.Cyan)),
            org.maplibre.android.style.layers.PropertyFactory.circleStrokeColor(Hud.hex(Hud.Navy)),
            org.maplibre.android.style.layers.PropertyFactory.circleStrokeWidth(1.5f)))
    }

    /** Blocking: renders a style around a point on the main thread via MapSnapshotter, waiting up to 25 s for tiles. */
    fun snapshot(c: Context, style: String, lat: Double, lon: Double, zoom: Double, pitch: Double, bearing: Double): ByteArray? {
        val done = java.util.concurrent.CountDownLatch(1)
        var out: ByteArray? = null
        var snap: org.maplibre.android.snapshotter.MapSnapshotter? = null
        android.os.Handler(android.os.Looper.getMainLooper()).post {
            try {
                init(c)
                val o = org.maplibre.android.snapshotter.MapSnapshotter.Options(512, 512)
                    .withPixelRatio(1f)
                    .withStyleBuilder(org.maplibre.android.maps.Style.Builder().fromJson(style))
                    .withCameraPosition(org.maplibre.android.camera.CameraPosition.Builder()
                        .target(org.maplibre.android.geometry.LatLng(lat, lon)).zoom(zoom).tilt(pitch).bearing(bearing).build())
                    .withLogo(false)
                snap = org.maplibre.android.snapshotter.MapSnapshotter(c.applicationContext, o)
                snap!!.start({ s ->
                    val bos = java.io.ByteArrayOutputStream()
                    s.bitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 82, bos)
                    out = bos.toByteArray(); done.countDown()
                }, { _ -> done.countDown() })
            } catch (e: Throwable) { done.countDown() }
        }
        if (!done.await(25, java.util.concurrent.TimeUnit.SECONDS)) android.os.Handler(android.os.Looper.getMainLooper()).post { snap?.cancel() }
        return out
    }
}
