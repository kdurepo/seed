package app.s.wear

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import androidx.a2ui.compose.runtime.A2uiMessageParser
import androidx.a2ui.compose.runtime.A2uiMessageProcessor
import androidx.a2ui.compose.ui.toJsonSchemaString
import androidx.a2ui.model.processor.A2uiMessageProcessor
import androidx.a2ui.model.processor.A2uiSurfaceModel
import androidx.a2ui.model.protocol.A2uiClientErrorMessage
import androidx.a2ui.model.protocol.A2uiClientEventMessage
import androidx.a2ui.model.protocol.A2uiException
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.a2ui.A2uiSurface
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

enum class Mood { Idle, Listening, Thinking, Speaking }

/** Material type scale shrunk for a 1.3-inch round screen. */
private val watchType = androidx.compose.material3.Typography().let { t ->
    fun androidx.compose.ui.text.TextStyle.s(size: Int) = copy(fontSize = size.sp, lineHeight = (size * 1.25f).sp)
    t.copy(
        headlineLarge = t.headlineLarge.s(22), headlineMedium = t.headlineMedium.s(20), headlineSmall = t.headlineSmall.s(18),
        titleLarge = t.titleLarge.s(17), titleMedium = t.titleMedium.s(15), bodyLarge = t.bodyLarge.s(14), bodyMedium = t.bodyMedium.s(13),
        labelLarge = t.labelLarge.s(13), labelMedium = t.labelMedium.s(11),
    )
}

/**
 * Memory: the launch screen is only Jarvis (a glowing point of light) and the AI settings button.
 * Every other screen is generated at run time: Jarvis answers with A2UI messages that the official
 * A2UI Compose renderer draws.
 */
class MemoryActivity : ComponentActivity(), Jarvis.Screen {
    companion object {
        fun openBody(ctx: Context, layer: Int) {
            ctx.startActivity(Intent(ctx, NativeActivity::class.java).putExtra("layer", layer).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private lateinit var jarvis: Jarvis
    private lateinit var processor: A2uiMessageProcessor
    private lateinit var catalogSchema: String
    private val parser = A2uiMessageParser()
    private val rendererErrors = CopyOnWriteArrayList<String>()
    private val worker = Executors.newSingleThreadExecutor()
    private var tts: TextToSpeech? = null

    internal var mood by mutableStateOf(Mood.Idle)
    internal var step by mutableStateOf("")
    internal var answer by mutableStateOf("")
    internal var showSettings by mutableStateOf(false)
    internal var showTyping by mutableStateOf(false)


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crash = SApp.lastCrash(this)
        if (crash != null) { safeScreen(crash); return }
        try { start() } catch (e: Throwable) { SApp.record(this, "start", e); safeScreen(SApp.lastCrash(this) ?: e.toString()) }
    }

    /** Plain-View screen with no Compose, A2UI or GL: always opens, shows the last error, and offers a retry. */
    private fun safeScreen(crash: String) {
        val pad = (resources.displayMetrics.density * 28).toInt()
        val col = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad * 2); setBackgroundColor(0xFF061226.toInt()) }
        fun tv(t: String, size: Float, color: Int) = android.widget.TextView(this).apply { text = t; textSize = size; setTextColor(color); gravity = android.view.Gravity.CENTER_HORIZONTAL }
        fun btn(t: String, go: () -> Unit) = android.widget.Button(this).apply { text = t; setTextColor(0xFF061226.toInt()); setBackgroundColor(0xFF4FE3FF.toInt()); setOnClickListener { go() } }
        col.addView(tv(getString(R.string.safe_title), 15f, 0xFF4FE3FF.toInt()))
        col.addView(btn(getString(R.string.safe_retry)) { SApp.clearCrash(this); recreate() })
        col.addView(btn(getString(R.string.safe_body)) { openBody(this, 0) })
        col.addView(tv(getString(R.string.safe_copy), 11f, 0xFF7FA6C0.toInt()))
        col.addView(tv(crash.take(2500), 9f, 0xFFDDF6FF.toInt()).apply { gravity = android.view.Gravity.START })
        setContentView(android.widget.ScrollView(this).apply { setBackgroundColor(0xFF061226.toInt()); addView(col) })
    }

    private fun start() {
        jarvis = Jarvis.get(this)
        jarvis.screen = this
        val catalogs = JarvisCatalog.create(this)
        catalogSchema = runCatching { catalogs.first().toJsonSchemaString() }.getOrDefault("")
        processor = A2uiMessageProcessor(catalogs)
        lifecycleScope.launch(Dispatchers.Default) { processor.collectMessages() }
        lifecycleScope.launch(Dispatchers.Default) {
            processor.outboundEvents.collect { e ->
                when (e) {
                    is A2uiClientErrorMessage -> rendererErrors.add("${e.code}: ${e.message} ${e.context}")
                    is A2uiClientEventMessage -> {
                        val o = JSONObject().put("event", e.type).put("surfaceId", e.surfaceId).put("componentId", e.componentId)
                            .put("context", JSONObject(e.context.mapValues { it.value?.toString() }))
                        e.clientDataModel?.let { o.put("dataModel", it.toString()) }
                        runOnUiThread { ask("[ui] $o") }
                    }
                    else -> {}
                }
            }
        }
        tts = TextToSpeech(this) { st -> if (st == TextToSpeech.SUCCESS) tts?.language = Locale.KOREAN }
        if (checkSelfPermission(Manifest.permission.BODY_SENSORS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.BODY_SENSORS, Manifest.permission.ACTIVITY_RECOGNITION, Manifest.permission.RECORD_AUDIO), 7)
        val prefs = getSharedPreferences("memory", 0)
        if (!prefs.getBoolean("notice", false)) {
            prefs.edit().putBoolean("notice", true).apply()
            android.app.AlertDialog.Builder(this).setMessage(R.string.start_notice).setPositiveButton(R.string.ok, null).show()
        }
        setContent { Root() }
    }

    override fun onDestroy() {
        if (::jarvis.isInitialized && jarvis.screen === this) jarvis.screen = null
        tts?.shutdown()
        recognizer?.destroy()
        super.onDestroy()
    }

    // ---------- Jarvis.Screen ----------

    override fun show(a2uiMessages: JSONArray): String? {
        rendererErrors.clear()
        val errors = ArrayList<String>()
        for (i in 0 until a2uiMessages.length()) {
            val raw = a2uiMessages.opt(i)
            val m = (raw as? JSONObject) ?: runCatching { JSONObject(raw.toString()) }.getOrNull()
            if (m == null) { errors.add("message $i is not an object"); continue }
            if (!m.has("version")) m.put("version", "v0.9")
            m.optJSONObject("createSurface")?.let { if (!it.has("catalogId")) it.put("catalogId", JarvisCatalog.ID) }
            try { processor.processMessage(parser.parse(m.toString())) }
            catch (e: A2uiException) { errors.add("message $i: ${e.message} at ${e.context}") }
        }
        Thread.sleep(400) // let the processor validate against the catalog
        errors.addAll(rendererErrors)
        return if (errors.isEmpty()) null else errors.joinToString("\n").take(3000)
    }

    override fun catalogSchema(): String = catalogSchema

    override fun openBody(layer: Int) = openBody(this, layer)

    // ---------- talking ----------

    private var recognizer: android.speech.SpeechRecognizer? = null

    /** Speech stays inside the app: SpeechRecognizer with no system dialog; the core turns green while listening. */
    private fun listen() {
        if (!jarvis.ready()) { showSettings = true; return }
        if (mood == Mood.Listening) { recognizer?.stopListening(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 8); return
        }
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) { showTyping = true; return }
        tts?.stop()
        val r = recognizer ?: android.speech.SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        r.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { mood = Mood.Listening; step = getString(R.string.memory_listening) }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { step = getString(R.string.memory_thinking) }
            override fun onError(e: Int) { mood = Mood.Idle; step = ""; if (e == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) showTyping = true }
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) step = it } }
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onResults(b: Bundle?) {
                val text = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text.isNullOrBlank()) { mood = Mood.Idle; step = "" } else ask(text)
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        mood = Mood.Listening
        step = getString(R.string.memory_listening)
        try { r.startListening(i) } catch (e: Exception) { mood = Mood.Idle; step = ""; showTyping = true }
    }

    private fun ask(text: String) {
        if (!jarvis.ready()) { showSettings = true; return }
        mood = Mood.Thinking
        step = getString(R.string.memory_thinking)
        tts?.stop()
        worker.execute {
            val reply = try {
                jarvis.ask(text) { kind, t -> runOnUiThread { step = if (kind == "tool") t.substringBefore(' ') else t.take(80) } }
            } catch (e: Exception) { getString(R.string.memory_error, e.message ?: e.toString()) }
            runOnUiThread {
                answer = reply
                step = ""
                mood = Mood.Speaking
                tts?.speak(reply, TextToSpeech.QUEUE_FLUSH, null, "jarvis")
                window.decorView.postDelayed({ if (mood == Mood.Speaking) mood = Mood.Idle }, 2500L + reply.length * 60L)
            }
        }
    }

    private fun clearScreens(surfaces: List<A2uiSurfaceModel>) {
        val a = JSONArray()
        surfaces.forEach { a.put(JSONObject().put("version", "v0.9").put("deleteSurface", JSONObject().put("surfaceId", it.id))) }
        worker.execute { show(a) }
        answer = ""
    }

    // ---------- UI ----------

    @Composable
    private fun Root() {
        MaterialTheme(colorScheme = darkColorScheme(primary = Hud.Cyan, onPrimary = Hud.Navy, secondary = Hud.Magenta, background = Hud.Navy,
            surface = Hud.Panel, onSurface = Hud.Text, surfaceVariant = Hud.Panel, onSurfaceVariant = Hud.Dim, surfaceContainer = Hud.Panel,
            surfaceContainerHigh = Hud.Panel, surfaceContainerHighest = Color(0xFF12284D), outline = Hud.Cyan.copy(alpha = .4f)), typography = watchType) {
            val surfaces by processor.activeSurfaces.collectAsState()
            Box(Modifier.fillMaxSize().background(Hud.Navy)) {
                HudBackdrop(mood == Mood.Thinking || mood == Mood.Listening, Modifier.fillMaxSize())
                if (surfaces.isEmpty()) {
                    Light(mood, Modifier.align(Alignment.Center).padding(bottom = 14.dp).size(150.dp))
                    Status(Modifier.align(Alignment.TopCenter).padding(top = 40.dp, start = 44.dp, end = 44.dp))
                    HudRoundButton(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp)) { showSettings = true }
                } else {
                    Column(
                        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 30.dp, vertical = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Light(mood, Modifier.size(70.dp))
                        if (step.isNotEmpty()) Text(step.replace('_', ' ').uppercase(), color = Hud.Magenta, fontSize = 9.sp, letterSpacing = 2.sp, maxLines = 1)
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Hud.Cyan) {
                            surfaces.forEach { s -> A2uiSurface(s, Modifier.fillMaxWidth().padding(vertical = 4.dp), transitionSpec = null) }
                        }
                        if (answer.isNotEmpty()) Bubble(answer, Modifier.padding(top = 8.dp))
                        Text("✕", color = Hud.Cyan, fontSize = 14.sp, textAlign = TextAlign.Center,
                            modifier = Modifier.padding(top = 10.dp).size(34.dp).clip(CircleShape).border(1.dp, Hud.Cyan.copy(alpha = .6f), CircleShape).clickable { clearScreens(surfaces) }.padding(top = 7.dp))
                        Spacer(Modifier.height(44.dp))
                    }
                }
                AnimatedVisibility(showSettings, enter = fadeIn(), exit = fadeOut()) { Settings { showSettings = false } }
                AnimatedVisibility(showTyping, enter = fadeIn(), exit = fadeOut()) { Typing { showTyping = false } }
            }
        }
    }

    /** Jarvis speech in a HUD pill, like the v2.7 body-scan bubble. */
    @Composable
    private fun Bubble(text: String, modifier: Modifier) {
        Text(text, color = Hud.Text, fontSize = 13.sp, textAlign = TextAlign.Center, lineHeight = 17.sp,
            modifier = modifier.clip(RoundedCornerShape(18.dp)).background(Hud.Navy.copy(alpha = .85f))
                .border(1.5.dp, Hud.Cyan.copy(alpha = .8f), RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 8.dp))
    }

    /** Circular HUD button with a glowing ring, holding the settings gear. */
    @Composable
    private fun HudRoundButton(modifier: Modifier, onClick: () -> Unit) {
        Box(modifier.size(46.dp).clip(CircleShape).background(Hud.Navy.copy(alpha = .9f)).border(1.5.dp, Hud.Cyan.copy(alpha = .75f), CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            Gear(Modifier.size(24.dp))
        }
    }

    @Composable
    private fun Status(modifier: Modifier) {
        val t = when {
            step.isNotEmpty() -> step
            answer.isNotEmpty() -> answer
            else -> ""
        }
        if (step.isNotEmpty()) Text(t.replace('_', ' ').uppercase(), color = Hud.Magenta, fontSize = 10.sp, letterSpacing = 2.sp, textAlign = TextAlign.Center, maxLines = 1, modifier = modifier)
        else if (t.isNotEmpty()) Bubble(t, modifier)
    }

    /** Jarvis: a breathing point of light. Faster and brighter while listening or thinking. */
    @Composable
    private fun Light(mood: Mood, modifier: Modifier) {
        val inf = rememberInfiniteTransition(label = "light")
        val period = when (mood) { Mood.Idle -> 3200; Mood.Listening -> 900; Mood.Thinking -> 1300; Mood.Speaking -> 700 }
        val pulse by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(period, easing = LinearEasing), RepeatMode.Reverse), label = "pulse")
        val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(if (mood == Mood.Idle) 14000 else 3000, easing = LinearEasing)), label = "spin")
        Canvas(modifier.combinedClickable(onClick = { listen() }, onLongClick = { if (jarvis.ready()) showTyping = true else showSettings = true })) {
            with(HudDraw) { core(size.minDimension / 2, pulse, spin, mood) }
        }
    }

    /** The only other control on the launch screen: AI connection settings. */
    @Composable
    private fun Gear(modifier: Modifier) {
        Canvas(modifier) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension * .26f
            for (i in 0 until 8) rotate(i * 45f, c) { drawLine(Hud.Cyan, Offset(c.x, c.y - r * 1.05f), Offset(c.x, c.y - r * 1.45f), strokeWidth = r * .38f) }
            drawCircle(Hud.Cyan, r * 1.05f, c, style = Stroke(width = r * .34f))
            drawCircle(Hud.Cyan, r * .32f, c)
        }
    }

    @Composable
    private fun Panel(content: @Composable () -> Unit) {
        Box(Modifier.fillMaxSize().background(Hud.Navy).clickable(enabled = false) {}) {
            HudBackdrop(false, Modifier.fillMaxSize())
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 40.dp, vertical = 30.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) { content(); Spacer(Modifier.height(30.dp)) }
        }
    }

    @Composable
    private fun HudButton(text: String, primary: Boolean, onClick: () -> Unit) {
        Text(
            text, color = if (primary) Hud.Navy else Hud.Cyan, fontSize = 14.sp,
            modifier = Modifier.clip(RoundedCornerShape(18.dp)).background(if (primary) Hud.Cyan else Color.Transparent)
                .border(1.dp, Hud.Cyan.copy(alpha = .7f), RoundedCornerShape(18.dp)).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        )
    }

    @Composable
    private fun hudField() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
        focusedBorderColor = Hud.Cyan, unfocusedBorderColor = Hud.Cyan.copy(alpha = .45f), focusedLabelColor = Hud.Cyan, unfocusedLabelColor = Hud.Dim,
        focusedContainerColor = Color(0xFF0B2246).copy(alpha = .8f), unfocusedContainerColor = Color(0xFF0B2246).copy(alpha = .6f),
        cursorColor = Hud.Magenta, focusedTextColor = Color.White, unfocusedTextColor = Hud.Text,
    )

    @Composable
    private fun Settings(close: () -> Unit) {
        var base by remember { mutableStateOf(jarvis.base()) }
        var model by remember { mutableStateOf(jarvis.model()) }
        var key by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        Panel {
            Text(stringResource(R.string.memory_settings), color = Hud.Cyan, fontSize = 15.sp, letterSpacing = 2.sp,
                modifier = Modifier.drawBehind { with(HudDraw) { brackets(Hud.Cyan, len = 8.dp.toPx(), w = 1.5.dp.toPx()) } }.padding(horizontal = 14.dp, vertical = 6.dp))
            OutlinedTextField(base, { base = it }, colors = hudField(), shape = RoundedCornerShape(10.dp), label = { Text(stringResource(R.string.memory_endpoint), fontSize = 11.sp) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(model, { model = it }, colors = hudField(), shape = RoundedCornerShape(10.dp), label = { Text(stringResource(R.string.memory_model), fontSize = 11.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(key, { key = it }, colors = hudField(), shape = RoundedCornerShape(10.dp), label = { Text(stringResource(if (jarvis.hasKey()) R.string.memory_key_saved else R.string.memory_key), fontSize = 11.sp) },
                singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            if (msg.isNotEmpty()) Text(msg, color = Hud.Dim, fontSize = 12.sp, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton(stringResource(R.string.memory_cancel), false, close)
                HudButton(stringResource(R.string.memory_save), true) {
                    try { jarvis.configure(base, model, key); msg = getString(R.string.memory_saved); close() }
                    catch (e: Exception) { msg = e.message ?: e.toString() }
                }
            }
        }
    }

    @Composable
    private fun Typing(close: () -> Unit) {
        var text by remember { mutableStateOf("") }
        Panel {
            Text(stringResource(R.string.memory_type), color = Hud.Cyan, fontSize = 15.sp, letterSpacing = 2.sp,
                modifier = Modifier.drawBehind { with(HudDraw) { brackets(Hud.Cyan, len = 8.dp.toPx(), w = 1.5.dp.toPx()) } }.padding(horizontal = 14.dp, vertical = 6.dp))
            OutlinedTextField(text, { text = it }, colors = hudField(), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth(), maxLines = 4)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton(stringResource(R.string.memory_cancel), false, close)
                HudButton(stringResource(R.string.memory_send), true) { if (text.isNotBlank()) { close(); ask(text.trim()) } }
            }
        }
    }
}
