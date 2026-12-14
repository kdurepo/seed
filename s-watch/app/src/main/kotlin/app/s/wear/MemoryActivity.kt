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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

enum class Mood { Idle, Listening, Thinking, Speaking }

/** A2UI protocol version spoken with the renderer. */
const val A2UI_VERSION = "v0.9"
/** Fraction of the screen radius where content starts fading towards the round rim. */
const val RIM_FADE_START = 0.82f
/** How often a finished answer checks whether the voice has stopped. */
const val SPEAK_CHECK_MS = 700L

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
    /** Text mode (menu switch): type instead of talk, answers shown silently. */
    internal var textMode by mutableStateOf(false)
    internal var showMenu by mutableStateOf(false)
    internal var showSessions by mutableStateOf(false)
    internal var showMcp by mutableStateOf(false)
    /** What the recognizer heard so far, shown big while listening. */
    internal var heard by mutableStateOf("")
    /** Microphone level 0..1 for the listening bars. */
    internal var level by mutableStateOf(0f)
    /** Jarvis's plan for the running request: one row per tool step. */
    internal val plan = androidx.compose.runtime.mutableStateListOf<PlanRow>()

    data class PlanRow(val tool: String, val label: String, val detail: String, val done: Boolean)


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val crash = SApp.lastCrash(this)
        if (crash != null) { safeScreen(crash); return }
        try { start(savedInstanceState) } catch (e: Throwable) { SApp.record(this, "start", e); safeScreen(SApp.lastCrash(this) ?: e.toString()) }
    }

    /** Plain-View screen with no Compose, A2UI or GL: always opens, shows the last error, and offers a retry. */
    private fun safeScreen(crash: String) {
        val pad = (resources.displayMetrics.density * 28).toInt()
        val col = android.widget.LinearLayout(this).apply { orientation = android.widget.LinearLayout.VERTICAL; setPadding(pad, pad, pad, pad * 2); setBackgroundColor(getColor(R.color.hud_navy)) }
        fun tv(t: String, size: Float, color: Int) = android.widget.TextView(this).apply { text = t; textSize = size; setTextColor(color); gravity = android.view.Gravity.CENTER_HORIZONTAL }
        fun btn(t: String, go: () -> Unit) = android.widget.Button(this).apply { text = t; setTextColor(getColor(R.color.hud_navy)); setBackgroundColor(getColor(R.color.hud_cyan)); setOnClickListener { go() } }
        col.addView(tv(getString(R.string.safe_title), 15f, getColor(R.color.hud_cyan)))
        col.addView(btn(getString(R.string.safe_retry)) { SApp.clearCrash(this); recreate() })
        col.addView(btn(getString(R.string.safe_body)) { openBody(this, 0) })
        col.addView(tv(getString(R.string.safe_copy), 11f, getColor(R.color.hud_dim)))
        col.addView(tv(crash.take(2500), 9f, getColor(R.color.hud_text)).apply { gravity = android.view.Gravity.START })
        setContentView(android.widget.ScrollView(this).apply { setBackgroundColor(getColor(R.color.hud_navy)); addView(col) })
    }

    private fun start(savedInstanceState: Bundle? = null) {
        Hud.init(this)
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
                        runOnUiThread { ask(getString(R.string.memory_ui_event, o.toString())) }
                    }
                    else -> {}
                }
            }
        }
        tts = TextToSpeech(this) { st ->
            if (st == TextToSpeech.SUCCESS) {
                tts?.language = Locale.forLanguageTag(getString(R.string.speech_locale))
                tts?.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(id: String?) {}
                    override fun onDone(id: String?) { runOnUiThread { if (mood == Mood.Speaking && askThread == null && tts?.isSpeaking != true) mood = Mood.Idle } }
                    @Deprecated("") override fun onError(id: String?) { runOnUiThread { if (mood == Mood.Speaking) mood = Mood.Idle } }
                })
            }
        }
        if (savedInstanceState == null) restoreSession()
        if (checkSelfPermission(Manifest.permission.BODY_SENSORS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(arrayOf(Manifest.permission.BODY_SENSORS, Manifest.permission.ACTIVITY_RECOGNITION), 7) // the microphone is asked for on the first tap to talk
        val prefs = getSharedPreferences("memory", 0)
        textMode = prefs.getBoolean("textMode", false)
        if (!prefs.getBoolean("notice", false)) {
            prefs.edit().putBoolean("notice", true).apply()
            android.app.AlertDialog.Builder(this).setMessage(R.string.start_notice).setPositiveButton(R.string.ok, null).show()
        }
        setContent { Scaled { Root() } }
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
            if (!m.has("version")) m.put("version", A2UI_VERSION)
            m.optJSONObject("updateComponents")?.optJSONArray("components")?.let { Jarvis.stackButtonRows(it) }
            m.optJSONObject("createSurface")?.let { cs ->
                if (!cs.has("catalogId")) cs.put("catalogId", JarvisCatalog.ID)
                // a new answer redraws its surface: replace one left from the previous answer instead of failing
                val id = cs.optString("surfaceId")
                if (processor.activeSurfaces.value.any { it.id == id })
                    runCatching { processor.processMessage(parser.parse(JSONObject().put("version", A2UI_VERSION).put("deleteSurface", JSONObject().put("surfaceId", id)).toString())) }
            }
            try { processor.processMessage(parser.parse(m.toString())) }
            catch (e: A2uiException) { errors.add("message $i: ${e.message} at ${e.context}") }
        }
        Thread.sleep(400) // let the processor validate against the catalog
        errors.addAll(rendererErrors)
        return if (errors.isEmpty()) null else errors.joinToString("\n").take(3000)
    }

    override fun catalogSchema(): String = catalogSchema

    override fun openBody(layer: Int) = openBody(this, layer)

    override fun requestLocation() {
        runOnUiThread { requestPermissions(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION), 9) }
    }

    override fun mapSnapshot(style: String, lat: Double, lon: Double, zoom: Double, pitch: Double, bearing: Double): ByteArray? =
        GeoMap.snapshot(this, style, lat, lon, zoom, pitch, bearing)

    // ---------- talking ----------

    private var recognizer: android.speech.SpeechRecognizer? = null

    /** Speech stays inside the app: SpeechRecognizer with no system dialog; the core turns green while listening. */
    private fun listen() {
        if (!jarvis.ready()) { showSettings = true; return }
        if (textMode) { showTyping = true; return }
        if (mood == Mood.Listening) { recognizer?.stopListening(); return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 8); return
        }
        if (!android.speech.SpeechRecognizer.isRecognitionAvailable(this)) { showTyping = true; return }
        tts?.stop()
        val r = recognizer ?: android.speech.SpeechRecognizer.createSpeechRecognizer(this).also { recognizer = it }
        r.setRecognitionListener(object : android.speech.RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) { mood = Mood.Listening; step = getString(R.string.memory_listening); heard = "" }
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) { level = ((v + 2f) / 12f).coerceIn(0f, 1f) }
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() { step = getString(R.string.memory_thinking) }
            override fun onError(e: Int) { mood = Mood.Idle; step = ""; if (e == android.speech.SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) showTyping = true }
            override fun onPartialResults(b: Bundle?) { b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.let { if (it.isNotBlank()) heard = it } }
            override fun onEvent(t: Int, b: Bundle?) {}
            override fun onResults(b: Bundle?) {
                val text = b?.getStringArrayList(android.speech.SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()
                if (text.isNullOrBlank()) { mood = Mood.Idle; step = "" } else ask(text)
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, getString(R.string.speech_language))
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        mood = Mood.Listening
        step = getString(R.string.memory_listening)
        heard = ""
        try { r.startListening(i) } catch (e: Exception) { mood = Mood.Idle; step = ""; showTyping = true }
    }

    @Volatile internal var askThread: Thread? = null

    private fun toolLabel(name: String): String {
        if (jarvis.mcp.owns(name)) return getString(R.string.tool_mcp, name.removePrefix("mcp_").substringAfter('_'))
        val key = if (name.startsWith("seed_")) "tool_seed" else "tool_$name"
        val id = resources.getIdentifier(key, "string", packageName)
        return if (id != 0) getString(id) else getString(R.string.memory_tool_busy)
    }

    internal fun ask(text: String) {
        if (!jarvis.ready()) { showSettings = true; return }
        stopAll(quiet = true)
        spoken = 0
        answer = ""
        plan.clear()
        heard = text
        mood = Mood.Thinking
        step = getString(R.string.memory_thinking)
        val t = Thread {
            val me = Thread.currentThread()
            val reply = try {
                jarvis.ask(text) { kind, t -> runOnUiThread {
                    if (askThread !== me) return@runOnUiThread
                    when (kind) {
                        "say" -> { answer = t; if (t.isNotEmpty() && !textMode) { mood = Mood.Speaking; speakDone(t, final = false) } }
                        "tool" -> {
                            val name = t.substringBefore(' ')
                            step = toolLabel(name)
                            // the same tool with the same input is one step, not a new row each time it runs
                            val detail = t.substringAfter(' ', "").take(60)
                            if (plan.none { it.tool == name && it.detail == detail }) {
                                if (name != "show_ui") plan.add(PlanRow(name, toolLabel(name).removeSuffix(getString(R.string.plan_busy_suffix)), detail, false))
                                else plan.add(PlanRow(name, getString(R.string.plan_build_screen), "", false))
                            }
                        }
                        "done" -> {
                            val i = plan.indexOfLast { it.tool == t && !it.done }
                            if (i >= 0) plan[i] = plan[i].copy(done = true)
                        }
                        else -> step = t.take(80)
                    }
                } }
            } catch (e: InterruptedException) { null }
            catch (e: Exception) { if (Thread.currentThread().isInterrupted) null else getString(R.string.memory_error, e.message ?: e.toString()) }
            runOnUiThread {
                if (askThread !== me) return@runOnUiThread // a newer request or Stop replaced this one
                askThread = null
                step = ""
                if (reply == null) { mood = Mood.Idle; return@runOnUiThread }
                answer = reply.ifBlank { if (jarvis.lastShown) "" else getString(R.string.memory_no_answer) }
                if (answer.isEmpty()) { mood = Mood.Idle; return@runOnUiThread }
                if (textMode) mood = Mood.Idle else {
                    mood = Mood.Speaking
                    speakDone(answer, final = true)
                }
            }
        }
        askThread = t
        t.start()
    }

    private var spoken = 0

    /**
     * Speaks the answer while it streams: each finished sentence is queued as soon as it arrives, the rest at the end.
     * Only the clean spoken text reaches here (no code, JSON or markup).
     */
    private fun speakDone(text: String, final: Boolean) {
        if (textMode) { if (final) mood = Mood.Idle; return }
        if (text.length < spoken || (spoken > 0 && !text.startsWith(answerSpokenPrefix))) {
            if (!final) return
            if (spoken == 0) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "jarvis"); spoken = text.length; answerSpokenPrefix = text }
            return
        }
        val rest = text.substring(spoken)
        val end = if (final) rest.length else rest.indexOfLast { it == '.' || it == '?' || it == '!' || it == '。' || it == '\n' } + 1
        if (end <= 0) return
        val chunk = rest.substring(0, end).trim()
        if (chunk.isNotEmpty()) tts?.speak(chunk, if (spoken == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, "jarvis$spoken")
        spoken += end
        answerSpokenPrefix = text.substring(0, spoken)
    }
    private var answerSpokenPrefix = ""

    /** One stop for everything: listening, the running request and speech. */
    internal fun stopAll(quiet: Boolean = false) {
        recognizer?.cancel()
        askThread?.let { app.s.hub.Llm.cancel(it) }
        askThread = null
        spoken = 0; answerSpokenPrefix = ""
        tts?.stop()
        if (!quiet && mood != Mood.Idle) step = ""
        mood = Mood.Idle
    }

    private fun restoreSession() {
        val screens = jarvis.screens()
        answer = jarvis.lastAnswer()
        if (screens.length() > 0) worker.execute { show(screens) }
    }

    private fun openSession(id: String?) {
        stopAll(quiet = true)
        val old = processor.activeSurfaces.value
        val a = JSONArray()
        old.forEach { a.put(JSONObject().put("version", A2UI_VERSION).put("deleteSurface", JSONObject().put("surfaceId", it.id))) }
        if (id == null) jarvis.newSession() else jarvis.open(id)
        answer = jarvis.lastAnswer()
        val screens = jarvis.screens()
        worker.execute { show(a); if (screens.length() > 0) show(screens) }
    }

    private fun clearScreens(surfaces: List<A2uiSurfaceModel>) {
        val a = JSONArray()
        surfaces.forEach { a.put(JSONObject().put("version", A2UI_VERSION).put("deleteSurface", JSONObject().put("surfaceId", it.id))) }
        worker.execute { show(a) }
        answer = ""
    }

    // ---------- UI ----------

    /** Scale the whole UI to the real window: layouts are designed for a 225 dp round face. */
    @Composable
    private fun Scaled(content: @Composable () -> Unit) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        val cfg = androidx.compose.ui.platform.LocalConfiguration.current
        val minDp = minOf(cfg.screenWidthDp, cfg.screenHeightDp).toFloat().coerceAtLeast(1f)
        val base = resources.getInteger(R.integer.ui_design_dp).toFloat()
        val lo = resources.getInteger(R.integer.ui_scale_min_pct) / 100f
        val hi = resources.getInteger(R.integer.ui_scale_max_pct) / 100f
        val f = (minDp / base).coerceIn(lo, hi)
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * f, d.fontScale.coerceAtMost(1.15f)),
            content = content)
    }

    @Composable
    private fun Root() {
        MaterialTheme(colorScheme = darkColorScheme(primary = Hud.Cyan, onPrimary = Hud.Navy, secondary = Hud.Magenta, background = Hud.Navy,
            surface = Hud.Panel, onSurface = Hud.Text, surfaceVariant = Hud.Panel, onSurfaceVariant = Hud.Dim, surfaceContainer = Hud.Panel,
            surfaceContainerHigh = Hud.Panel, surfaceContainerHighest = Hud.PanelHi, outline = Hud.Cyan.copy(alpha = .4f)), typography = watchType) {
            val surfaces by processor.activeSurfaces.collectAsState()
            // Speaking ends when the request is finished and the voice is silent. Sentences spoken while the answer was
            // still streaming can finish before the request does, leaving no utterance whose onDone would end it.
            androidx.compose.runtime.LaunchedEffect(mood) {
                while (mood == Mood.Speaking) {
                    kotlinx.coroutines.delay(SPEAK_CHECK_MS)
                    if (askThread == null && tts?.isSpeaking != true) mood = Mood.Idle
                }
            }
            Box(Modifier.fillMaxSize().background(Hud.Navy)) {
                HudBackdrop(mood == Mood.Thinking || mood == Mood.Listening, Modifier.fillMaxSize())
                // the plan of a new request takes the screen until the first words of the answer arrive, even over the last screen
                if ((surfaces.isEmpty() || (mood == Mood.Thinking && plan.isNotEmpty())) && answer.isEmpty()) {
                    when {
                        mood == Mood.Listening -> ListenView()
                        mood == Mood.Thinking && plan.isNotEmpty() -> WorkView()
                        else -> LaunchView()
                    }
                } else {
                    Column(
                        // round screen: content fades out towards the rim instead of being cut by it, the side margins keep
                        // cards inside the circle, and the end padding lets the last row scroll up to the middle
                        Modifier.fillMaxSize()
                            .graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                            .drawWithContent {
                                drawContent()
                                drawRect(Brush.radialGradient(0f to Color.Black, RIM_FADE_START to Color.Black, 1f to Color.Transparent,
                                    center = center, radius = size.minDimension / 2), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                            }
                            .verticalScroll(rememberScrollState()).padding(start = 30.dp, end = 30.dp, top = 18.dp, bottom = 64.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Light(mood, Modifier.size(56.dp))
                        if (step.isNotEmpty()) Text(step, color = Hud.Magenta, fontSize = 9.sp, letterSpacing = 2.sp, maxLines = 1)
                        if (answer.isNotEmpty()) Bubble(answer, Modifier.padding(horizontal = 4.dp))
                        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides Hud.Cyan) {
                            surfaces.forEach { s -> A2uiSurface(s, Modifier.fillMaxWidth(), transitionSpec = null) }
                        }
                        Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (mood != Mood.Idle) HudRoundButton(Modifier, Glyph.Stop, Hud.Amber, 38.dp) { stopAll() }
                            HudRoundButton(Modifier, Glyph.Close, Hud.Cyan, 38.dp) { clearScreens(surfaces) }
                            HudRoundButton(Modifier, Glyph.Gear, Hud.Cyan, 38.dp) { showMenu = true }
                        }
                        Spacer(Modifier.height(44.dp))
                    }
                }
                AnimatedVisibility(showMenu, enter = fadeIn(), exit = fadeOut()) { Menu { showMenu = false } }
                AnimatedVisibility(showSessions, enter = fadeIn(), exit = fadeOut()) { Sessions { showSessions = false } }
                AnimatedVisibility(showSettings, enter = fadeIn(), exit = fadeOut()) { Settings { showSettings = false } }
                AnimatedVisibility(showMcp, enter = fadeIn(), exit = fadeOut()) { McpPanel { showMcp = false } }
                AnimatedVisibility(showTyping, enter = fadeIn(), exit = fadeOut()) { Typing { showTyping = false } }
            }
        }
    }

    /** Waiting: time, date, the point of light and one hint; the only control is the gear. */
    @Composable
    private fun BoxScope.LaunchView() {
        var now by remember { mutableStateOf(System.currentTimeMillis()) }
        androidx.compose.runtime.LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); kotlinx.coroutines.delay(15_000) } }
        val d = java.util.Date(now)
        Column(Modifier.align(Alignment.TopCenter).padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(java.text.SimpleDateFormat(getString(R.string.clock_time_format), java.util.Locale.getDefault()).format(d),
                color = Hud.Text, fontSize = 18.sp, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, letterSpacing = 1.sp)
            Text(java.text.SimpleDateFormat(getString(R.string.clock_date_format), java.util.Locale.getDefault()).format(d), color = Hud.Dim, fontSize = 8.sp)
        }
        Light(mood, Modifier.align(Alignment.Center).padding(top = 6.dp).size(92.dp))
        Text(if (mood == Mood.Thinking) getString(R.string.memory_thinking) else getString(if (textMode) R.string.hint_tap_to_type else R.string.hint_tap_to_talk),
            color = if (mood == Mood.Thinking) Hud.Cyan else Hud.Dim, fontSize = 9.sp,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 44.dp))
        if (mood == Mood.Idle) HudRoundButton(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), Glyph.Gear, size = 26.dp) { showMenu = true }
        else HudRoundButton(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), Glyph.Stop, Hud.Amber, 26.dp) { stopAll() }
    }

    /** Listening: green core, live level bars and the words as they are heard. */
    @Composable
    private fun BoxScope.ListenView() {
        Column(Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(top = 30.dp, start = 30.dp, end = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(getString(R.string.memory_listening), color = Hud.Green, fontSize = 8.sp, letterSpacing = 2.sp)
            Light(mood, Modifier.size(36.dp))
            val inf = rememberInfiniteTransition(label = "bars")
            val ph by inf.animateFloat(0f, 6.283f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "ph")
            Canvas(Modifier.fillMaxWidth(.6f).height(22.dp)) {
                val n = 11; val w = 2.dp.toPx(); val gap = (size.width - n * w) / (n - 1)
                for (i in 0 until n) {
                    val env = 1f - kotlin.math.abs(i - (n - 1) / 2f) / ((n - 1) / 2f) * .6f
                    val h = size.height * (.15f + .85f * env * (.35f + .65f * level) * (.6f + .4f * kotlin.math.sin(ph + i * .9f)).coerceAtLeast(.1f))
                    val x = i * (w + gap)
                    drawRoundRect(Hud.Green, Offset(x, (size.height - h) / 2), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(w / 2))
                }
            }
            Text(heard, color = Hud.Text, fontSize = 12.sp, lineHeight = 16.sp, textAlign = TextAlign.Center, maxLines = 4)
        }
        HudRoundButton(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), Glyph.Stop, Hud.Amber, 26.dp) { stopAll() }
    }

    /** Working: the plan Jarvis made for this request, one row per step, ticked as each finishes. */
    @Composable
    private fun BoxScope.WorkView() {
        Column(Modifier.fillMaxSize().padding(top = 20.dp, start = 36.dp, end = 32.dp, bottom = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Light(mood, Modifier.size(24.dp))
            val done = plan.count { it.done }
            Text(getString(R.string.plan_progress, plan.size, minOf(done + 1, plan.size)), color = Hud.Dim, fontSize = 7.sp, letterSpacing = 1.sp)
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                val active = plan.indexOfFirst { !it.done }
                plan.forEachIndexed { i, r ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Canvas(Modifier.size(11.dp)) {
                            val c = center; val rad = size.minDimension / 2
                            when {
                                r.done -> {
                                    drawCircle(Hud.Cyan, rad, c)
                                    val p = androidx.compose.ui.graphics.Path().apply { moveTo(size.width * .3f, size.height * .52f); lineTo(size.width * .45f, size.height * .66f); lineTo(size.width * .72f, size.height * .36f) }
                                    drawPath(p, Hud.Navy, style = Stroke(1.2.dp.toPx(), cap = StrokeCap.Round))
                                }
                                i == active -> { drawCircle(Hud.Cyan, rad * .85f, c, style = Stroke(1.dp.toPx())); drawCircle(Hud.Cyan, rad * .35f, c) }
                                else -> drawCircle(Hud.Dim.copy(alpha = .5f), rad * .85f, c, style = Stroke(1.dp.toPx()))
                            }
                        }
                        Column {
                            Text(r.label, color = if (i == active) Hud.White else Hud.Text, fontSize = 10.sp, fontWeight = if (i == active) androidx.compose.ui.text.font.FontWeight.SemiBold else null, maxLines = 1)
                            if (r.detail.isNotEmpty()) Text(r.detail, color = Hud.Dim, fontSize = 7.sp, maxLines = 1, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                        }
                    }
                }
            }
        }
        HudRoundButton(Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), Glyph.Stop, Hud.Amber, 26.dp) { stopAll() }
    }

    /** Jarvis speech: plain centred text, already cleaned of any markup. */
    @Composable
    private fun Bubble(text: String, modifier: Modifier) {
        Text(text, color = Hud.Text, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 19.sp, modifier = modifier.padding(horizontal = 6.dp, vertical = 4.dp))
    }

    enum class Glyph { Gear, Stop, Close, Plus, Trash }

    /** Circular HUD button with a glowing ring and a drawn glyph (no text icons). */
    @Composable
    private fun HudRoundButton(modifier: Modifier, glyph: Glyph, tint: Color = Hud.Cyan, size: androidx.compose.ui.unit.Dp = 46.dp, onClick: () -> Unit) {
        Box(modifier.size(size).clip(CircleShape).background(Hud.Navy.copy(alpha = .9f)).border(1.5.dp, tint.copy(alpha = .75f), CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
            GlyphIcon(glyph, tint, Modifier.size(size * .5f))
        }
    }

    @Composable
    private fun GlyphIcon(glyph: Glyph, tint: Color, modifier: Modifier) {
        if (glyph == Glyph.Gear) { Gear(modifier, tint); return }
        Canvas(modifier) {
            val w = size.width; val sw = w * .12f
            when (glyph) {
                Glyph.Stop -> drawRoundRect(tint, Offset(w * .18f, w * .18f), androidx.compose.ui.geometry.Size(w * .64f, w * .64f), androidx.compose.ui.geometry.CornerRadius(w * .1f))
                Glyph.Close -> { drawLine(tint, Offset(w * .2f, w * .2f), Offset(w * .8f, w * .8f), sw); drawLine(tint, Offset(w * .8f, w * .2f), Offset(w * .2f, w * .8f), sw) }
                Glyph.Plus -> { drawLine(tint, Offset(w * .5f, w * .15f), Offset(w * .5f, w * .85f), sw); drawLine(tint, Offset(w * .15f, w * .5f), Offset(w * .85f, w * .5f), sw) }
                Glyph.Trash -> { drawLine(tint, Offset(w * .15f, w * .25f), Offset(w * .85f, w * .25f), sw); drawRect(tint, Offset(w * .25f, w * .3f), androidx.compose.ui.geometry.Size(w * .5f, w * .58f), style = Stroke(sw * .8f)); drawLine(tint, Offset(w * .4f, w * .12f), Offset(w * .6f, w * .12f), sw) }
                else -> {}
            }
        }
    }

    @Composable
    private fun Status(modifier: Modifier) {
        val t = when {
            step.isNotEmpty() -> step
            answer.isNotEmpty() -> answer
            else -> ""
        }
        if (step.isNotEmpty()) Text(t, color = Hud.Magenta, fontSize = 10.sp, letterSpacing = 2.sp, textAlign = TextAlign.Center, maxLines = 1, modifier = modifier)
        else if (t.isNotEmpty()) Bubble(t, modifier)
    }

    /** Jarvis: a breathing point of light. Faster and brighter while listening or thinking. */
    @Composable
    private fun Light(mood: Mood, modifier: Modifier) {
        val inf = rememberInfiniteTransition(label = "light")
        val period = when (mood) { Mood.Idle -> 3200; Mood.Listening -> 900; Mood.Thinking -> 1300; Mood.Speaking -> 700 }
        val pulse by inf.animateFloat(0f, 1f, infiniteRepeatable(tween(period, easing = LinearEasing), RepeatMode.Reverse), label = "pulse")
        val spin by inf.animateFloat(0f, 360f, infiniteRepeatable(tween(if (mood == Mood.Idle) 14000 else 3000, easing = LinearEasing)), label = "spin")
        Canvas(modifier.combinedClickable(onClick = { if (mood == Mood.Thinking || mood == Mood.Speaking) stopAll() else listen() }, onLongClick = { if (jarvis.ready()) showTyping = true else showSettings = true })) {
            with(HudDraw) { core(size.minDimension / 2, pulse, spin, mood) }
        }
    }

    /** The only other control on the launch screen: AI connection settings. */
    @Composable
    private fun Gear(modifier: Modifier, tint: Color = Hud.Cyan) {
        Canvas(modifier) {
            val c = Offset(size.width / 2, size.height / 2)
            val r = size.minDimension * .26f
            for (i in 0 until 8) rotate(i * 45f, c) { drawLine(tint, Offset(c.x, c.y - r * 1.05f), Offset(c.x, c.y - r * 1.45f), strokeWidth = r * .38f) }
            drawCircle(tint, r * 1.05f, c, style = Stroke(width = r * .34f))
            drawCircle(tint, r * .32f, c)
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
        focusedContainerColor = Hud.Glass.copy(alpha = .8f), unfocusedContainerColor = Hud.Glass.copy(alpha = .6f),
        cursorColor = Hud.Magenta, focusedTextColor = Hud.White, unfocusedTextColor = Hud.Text,
    )

    @Composable
    private fun PanelTitle(text: String) {
        Text(text, color = Hud.Cyan, fontSize = 15.sp, letterSpacing = 2.sp,
            modifier = Modifier.drawBehind { with(HudDraw) { brackets(Hud.Cyan, len = 8.dp.toPx(), w = 1.5.dp.toPx()) } }.padding(horizontal = 14.dp, vertical = 6.dp))
    }

    @Composable
    private fun MenuRow(text: String, sub: String?, onClick: () -> Unit) {
        Column(with(HudDraw) { Modifier.fillMaxWidth().hudPanel() }.clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp)) {
            Text(text, color = Hud.White, fontSize = 14.sp)
            if (!sub.isNullOrEmpty()) Text(sub, color = Hud.Dim, fontSize = 10.sp, maxLines = 1)
        }
    }

    @Composable
    private fun Menu(close: () -> Unit) {
        Panel {
            PanelTitle(stringResource(R.string.memory_menu))
            MenuRow(stringResource(R.string.memory_sessions), jarvis.sessionTitle.ifEmpty { stringResource(R.string.memory_session_untitled) }) { close(); showSessions = true }
            MenuRow(stringResource(R.string.memory_settings), jarvis.model()) { close(); showSettings = true }
            MenuRow(stringResource(R.string.text_mode), stringResource(if (textMode) R.string.text_mode_on else R.string.text_mode_off)) {
                textMode = !textMode
                getSharedPreferences("memory", 0).edit().putBoolean("textMode", textMode).apply()
                if (textMode) { tts?.stop(); recognizer?.cancel(); if (mood == Mood.Speaking || mood == Mood.Listening) mood = Mood.Idle }
            }
            val servers = remember { jarvis.mcp.list() }
            var toolCount = 0
            for (i in 0 until servers.length()) toolCount += maxOf(0, servers.getJSONObject(i).optInt("tools"))
            MenuRow(stringResource(R.string.mcp_title), stringResource(R.string.mcp_menu_sub, servers.length(), toolCount)) { close(); showMcp = true }
            HudRoundButton(Modifier.padding(top = 6.dp), Glyph.Close, Hud.Cyan, 38.dp, close)
        }
    }

    @Composable
    private fun Sessions(close: () -> Unit) {
        var list by remember { mutableStateOf(jarvis.sessions()) }
        val fmt = remember { java.text.SimpleDateFormat(getString(R.string.memory_list_date), Locale.getDefault()) }
        Panel {
            PanelTitle(stringResource(R.string.memory_sessions))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudRoundButton(Modifier, Glyph.Plus, Hud.Cyan, 38.dp) { openSession(null); close() }
                Text(stringResource(R.string.memory_new_session), color = Hud.Cyan, fontSize = 13.sp)
            }
            if (list.length() == 0) Text(stringResource(R.string.memory_session_empty), color = Hud.Dim, fontSize = 12.sp)
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                val id = o.getString("id")
                val current = o.optBoolean("current")
                Row(with(HudDraw) { Modifier.fillMaxWidth().hudPanel(if (current) Hud.Magenta else Hud.Cyan) }.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { openSession(id); close() }) {
                        Text(o.optString("title").ifEmpty { stringResource(R.string.memory_session_untitled) }, color = Hud.White, fontSize = 13.sp, maxLines = 1)
                        Text(fmt.format(java.util.Date(o.optLong("updated"))) + "  ·  " + stringResource(R.string.memory_session_count, o.optInt("turns")) + if (current) "  ·  " + stringResource(R.string.memory_session_current) else "",
                            color = if (current) Hud.Magenta else Hud.Dim, fontSize = 9.sp, maxLines = 1)
                    }
                    HudRoundButton(Modifier, Glyph.Trash, Hud.Magenta, 30.dp) {
                        if (current) openSession(null)
                        jarvis.delete(id); list = jarvis.sessions()
                    }
                }
            }
            HudRoundButton(Modifier.padding(top = 6.dp), Glyph.Close, Hud.Cyan, 38.dp, close)
        }
    }

    @Composable
    private fun Settings(close: () -> Unit) {
        var base by remember { mutableStateOf(jarvis.base()) }
        var model by remember { mutableStateOf(jarvis.model()) }
        var key by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        Panel {
            PanelTitle(stringResource(R.string.memory_settings))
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
    private fun McpPanel(close: () -> Unit) {
        var list by remember { mutableStateOf(jarvis.mcp.list()) }
        var name by remember { mutableStateOf("") }
        var url by remember { mutableStateOf("") }
        var token by remember { mutableStateOf("") }
        var msg by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()
        Panel {
            PanelTitle(stringResource(R.string.mcp_title))
            if (list.length() == 0) Text(stringResource(R.string.mcp_empty), color = Hud.Dim, fontSize = 12.sp)
            for (i in 0 until list.length()) {
                val o = list.getJSONObject(i)
                val n = o.getString("name")
                val err = o.optString("error")
                Row(with(HudDraw) { Modifier.fillMaxWidth().hudPanel(if (err.isEmpty()) Hud.Cyan else Hud.Magenta) }.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).clickable { name = n; url = o.optString("url"); token = "" }) {
                        Text(n, color = Hud.White, fontSize = 13.sp, maxLines = 1)
                        Text(if (err.isNotEmpty()) stringResource(R.string.mcp_failed, err) else if (o.optInt("tools", -1) >= 0) stringResource(R.string.mcp_tools, o.optInt("tools")) else stringResource(R.string.mcp_connecting),
                            color = if (err.isEmpty()) Hud.Dim else Hud.Magenta, fontSize = 9.sp, maxLines = 2)
                    }
                    HudRoundButton(Modifier, Glyph.Trash, Hud.Magenta, 30.dp) { jarvis.mcp.remove(n); list = jarvis.mcp.list() }
                }
            }
            val known = (0 until list.length()).any { list.getJSONObject(it).getString("name") == app.s.wear.memory.Mcp.slug(name) && list.getJSONObject(it).optBoolean("hasToken") }
            OutlinedTextField(name, { name = it }, colors = hudField(), shape = RoundedCornerShape(10.dp), label = { Text(stringResource(R.string.mcp_name), fontSize = 11.sp) }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(url, { url = it }, colors = hudField(), shape = RoundedCornerShape(10.dp), label = { Text(stringResource(R.string.mcp_url), fontSize = 11.sp) }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(token, { token = it }, colors = hudField(), shape = RoundedCornerShape(10.dp), label = { Text(stringResource(if (known) R.string.mcp_token_saved else R.string.mcp_token), fontSize = 11.sp) },
                singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            if (msg.isNotEmpty()) Text(msg, color = Hud.Dim, fontSize = 12.sp, textAlign = TextAlign.Center)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton(stringResource(R.string.memory_cancel), false, close)
                HudButton(stringResource(if (busy) R.string.mcp_connecting else R.string.mcp_add), true) {
                    if (busy) return@HudButton
                    if (app.s.wear.memory.Mcp.slug(name).isEmpty()) { msg = getString(R.string.mcp_bad_name); return@HudButton }
                    if (!url.trim().startsWith("https://") && !url.trim().startsWith("http://")) { msg = getString(R.string.mcp_bad_url); return@HudButton }
                    busy = true; msg = getString(R.string.mcp_connecting)
                    val (n, u, t) = Triple(name, url, token)
                    scope.launch {
                        msg = try {
                            val c = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { jarvis.mcp.add(n, u, t) }
                            name = ""; url = ""; token = ""
                            getString(R.string.mcp_tools, c)
                        } catch (e: Exception) { getString(R.string.mcp_failed, e.message ?: e.toString()) }
                        list = jarvis.mcp.list(); busy = false
                    }
                }
            }
        }
    }

    @Composable
    private fun Typing(close: () -> Unit) {
        var text by remember { mutableStateOf("") }
        Panel {
            PanelTitle(stringResource(if (textMode) R.string.text_mode_input else R.string.memory_type))
            OutlinedTextField(text, { text = it }, colors = hudField(), shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth(), maxLines = 4)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HudButton(stringResource(R.string.memory_cancel), false, close)
                HudButton(stringResource(R.string.memory_send), true) { if (text.isNotBlank()) { close(); ask(text.trim()) } }
            }
        }
    }
}
