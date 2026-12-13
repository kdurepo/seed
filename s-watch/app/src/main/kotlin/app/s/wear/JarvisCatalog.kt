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

/** HUD palette (AGENTS.md: navy, neon cyan, magenta accents). */
internal object Hud {
    val Navy = Color(0xFF061226)
    val Panel = Color(0xFF0B1D3A)
    val Cyan = Color(0xFF4FE3FF)
    val Magenta = Color(0xFFFF4FD8)
    val Text = Color(0xFFDDF6FF)
    val Dim = Color(0xFF7FA6C0)
}

/**
 * The component catalog Jarvis can draw with: the A2UI basic catalog (Material 3 renderer, Apache-2.0)
 * plus two watch components, Chart and Body3D. Catalog id s://jarvis/catalog/v1.
 */
internal object JarvisCatalog {
    const val ID = "s://jarvis/catalog/v1"

    fun create(context: Context): List<A2uiCatalog> {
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
            components = basic.components + listOf(ChartComponent, Body3DComponent),
            functions = basic.functions.toList(),
            themeSchema = basic.themeSchema,
            title = "Jarvis watch catalog",
            description = "A2UI basic catalog plus Chart and Body3D for a round watch screen",
        )
        return listOf(jarvis, basic)
    }
}

/** https images (and data: URIs) decoded off the main thread. */
internal object NetImage : A2uiBasicCatalogV1.Image {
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
            c.setRequestProperty("User-Agent", "S-Jarvis/3.0")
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
        LinkButton("▶", url, modifier)
}

internal object LinkAudio : A2uiBasicCatalogV1.AudioPlayer {
    @Composable
    override fun A2uiComponentScope.TypedContent(url: String, description: String?, accessibility: A2uiBasicCatalogV1.AccessibilityAttributes?, modifier: Modifier) =
        LinkButton("♪ " + (description ?: ""), url, modifier)
}

/** Line or bar chart of a number list, literal or bound to the data model. */
internal object ChartComponent : A2uiComponent {
    val Values = A2uiProperty.dynamicAny(key = "values", required = true, description = "Numbers to plot, a literal array or a data binding {\"path\":\"/series\"}.")
    val Title = A2uiProperty.dynamicString(key = "title", description = "Chart title.")
    val Unit = A2uiProperty.string(key = "unit", description = "Unit shown after the last value.")
    val Kind = A2uiProperty.string(key = "kind", description = "line (default) or bar.")

    override val name = "Chart"
    override val description = "Line or bar chart of a numeric series, sized for a watch."
    override val properties: List<A2uiProperty<*>> = listOf(Values, Title, Unit, Kind)

    @Composable
    override fun A2uiComponentScope.Content(properties: A2uiComponentProperties, modifier: Modifier) {
        val raw = properties.bind(Values)
        val values = (raw as? List<*>)?.mapNotNull { (it as? Number)?.toFloat() ?: it?.toString()?.toFloatOrNull() } ?: emptyList()
        val title = properties.bind(Title)
        val unit = properties[Unit] ?: ""
        val bar = properties[Kind] == "bar"
        ChartView(values, title, unit, bar, modifier)
    }
}

@Composable
internal fun ChartView(values: List<Float>, title: String?, unit: String, bar: Boolean, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            if (!title.isNullOrBlank()) Text(title.uppercase(), color = Hud.Cyan, fontSize = 10.sp, letterSpacing = 1.5.sp, modifier = Modifier.weight(1f))
            values.lastOrNull()?.let { Text((fmt(it) + " " + unit).trim(), color = Hud.Text, fontSize = 12.sp) }
        }
        Canvas(Modifier.fillMaxWidth().height(64.dp).padding(top = 4.dp)) {
            val gx = size.width / 8
            for (g in 0..8) drawLine(Hud.Cyan.copy(alpha = .07f), Offset(g * gx, 0f), Offset(g * gx, size.height))
            for (g in 0..3) { val y = size.height * g / 3f; drawLine(Hud.Cyan.copy(alpha = if (g == 3) .35f else .08f), Offset(0f, y), Offset(size.width, y)) }
            if (values.isEmpty()) return@Canvas
            val lo = values.min(); val hi = values.max(); val span = if (hi - lo < 1e-9f) 1f else hi - lo
            if (bar) {
                val w = size.width / values.size
                val base = minOf(lo, 0f)
                values.forEachIndexed { i, v ->
                    val h = (v - base) / (hi - base).coerceAtLeast(1e-9f) * size.height
                    val l = i * w + w * .18f
                    drawRect(Brush.verticalGradient(listOf(Hud.Cyan, Hud.Cyan.copy(alpha = .15f)), size.height - h, size.height), Offset(l, size.height - h), androidx.compose.ui.geometry.Size(w * .64f, h))
                    drawLine(Color.White, Offset(l, size.height - h), Offset(l + w * .64f, size.height - h), 2f)
                }
            } else {
                val pts = values.mapIndexed { i, v -> Offset(if (values.size == 1) size.width / 2 else size.width * i / (values.size - 1), size.height - (v - lo) / span * size.height * .9f - size.height * .05f) }
                val line = Path().apply { pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
                val area = Path().apply { addPath(line); lineTo(pts.last().x, size.height); lineTo(pts.first().x, size.height); close() }
                drawPath(area, Brush.verticalGradient(listOf(Hud.Cyan.copy(alpha = .28f), Color.Transparent)))
                drawPath(line, Hud.Cyan.copy(alpha = .3f), style = Stroke(width = 8f))
                drawPath(line, Hud.Cyan, style = Stroke(width = 2.5f))
                drawCircle(Hud.Magenta.copy(alpha = .4f), 9f, pts.last())
                drawCircle(Color.White, 4f, pts.last())
            }
        }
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
                    }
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
