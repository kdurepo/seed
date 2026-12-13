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
    Column(modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        if (!title.isNullOrBlank() || values.isNotEmpty()) {
            val last = values.lastOrNull()
            Text(
                listOfNotNull(title, last?.let { (fmt(it) + " " + unit).trim() }).joinToString("  "),
                color = Hud.Dim, fontSize = 12.sp,
            )
        }
        Canvas(Modifier.fillMaxWidth().height(70.dp)) {
            if (values.isEmpty()) return@Canvas
            val lo = values.min(); val hi = values.max(); val span = if (hi - lo < 1e-9f) 1f else hi - lo
            for (g in 0..2) { val y = size.height * g / 2f; drawLine(Hud.Cyan.copy(alpha = .12f), Offset(0f, y), Offset(size.width, y)) }
            if (bar) {
                val w = size.width / values.size
                values.forEachIndexed { i, v ->
                    val h = (v - minOf(lo, 0f)) / (hi - minOf(lo, 0f)).coerceAtLeast(1e-9f) * size.height
                    drawRect(Brush.verticalGradient(listOf(Hud.Cyan, Hud.Magenta.copy(alpha = .5f))), Offset(i * w + w * .15f, size.height - h), androidx.compose.ui.geometry.Size(w * .7f, h))
                }
            } else {
                val p = Path()
                values.forEachIndexed { i, v ->
                    val x = if (values.size == 1) size.width / 2 else size.width * i / (values.size - 1)
                    val y = size.height - (v - lo) / span * size.height
                    if (i == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                drawPath(p, Hud.Cyan.copy(alpha = .25f), style = Stroke(width = 7f))
                drawPath(p, Hud.Cyan, style = Stroke(width = 2.5f))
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
        Column(
            modifier.fillMaxWidth().clickable { MemoryActivity.openBody(ctx, layer) }.padding(6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            BodyGlyph(layer, Modifier.size(84.dp))
            Text(label, color = Hud.Cyan, fontSize = 13.sp)
        }
    }
}

/** Simple holographic body outline used as the Body3D preview. */
@Composable
internal fun BodyGlyph(layer: Int, modifier: Modifier) {
    val c = when (layer) { 1 -> Color(0xFFFF4D7A); 2 -> Color(0xFFD06BFF); 3 -> Color(0xFF5CF2C8); 4 -> Color(0xFFA98BFF); else -> Hud.Cyan }
    Canvas(modifier) {
        val w = size.width; val h = size.height; val s = Stroke(width = 2.5f)
        drawCircle(c, radius = h * .08f, center = Offset(w / 2, h * .12f), style = s)
        val p = Path().apply {
            moveTo(w / 2, h * .2f); lineTo(w / 2, h * .58f)
            moveTo(w * .3f, h * .45f); lineTo(w * .36f, h * .26f); lineTo(w * .64f, h * .26f); lineTo(w * .7f, h * .45f)
            moveTo(w / 2, h * .58f); lineTo(w * .42f, h * .95f)
            moveTo(w / 2, h * .58f); lineTo(w * .58f, h * .95f)
        }
        drawPath(p, c.copy(alpha = .3f), style = Stroke(width = 8f))
        drawPath(p, c, style = s)
        drawCircle(Brush.radialGradient(listOf(c.copy(alpha = .8f), Color.Transparent), center = Offset(w / 2, h * .32f), radius = h * .12f), radius = h * .12f, center = Offset(w / 2, h * .32f))
    }
}
