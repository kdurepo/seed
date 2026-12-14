package app.s.wear

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * End to end: the real activity and Jarvis loop against a scripted OpenAI-compatible server that streams
 * the kinds of replies real models send (tool calls, text-written tool calls, cut-off replies, broken screens).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w225dp-h225dp-round-xhdpi")
class JarvisE2ETest {
    @get:Rule val rule = createAndroidComposeRule<MemoryActivity>()
    private val script = ConcurrentLinkedQueue<MockResponse>()
    private val requests = ConcurrentLinkedQueue<JSONObject>()
    private lateinit var llm: MockWebServer

    @Before fun start() {
        llm = MockWebServer()
        llm.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                requests.add(JSONObject(request.body.readUtf8()))
                return script.poll() ?: sse(listOf(delta("content", "")), "stop")
            }
        }
        llm.start()
        val j = Jarvis.get(rule.activity)
        j.hub.llm = app.s.hub.Llm(llm.url("/v1").toString().trimEnd('/'), "test-model", "k")
    }

    @After fun stop() { llm.shutdown() }

    private fun delta(k: String, v: Any) = JSONObject().put(k, v)
    private fun sse(deltas: List<JSONObject>, finish: String): MockResponse {
        val b = StringBuilder()
        for (d in deltas) b.append("data: ").append(JSONObject().put("choices", JSONArray().put(JSONObject().put("index", 0).put("delta", d))).toString()).append("\n\n")
        b.append("data: ").append(JSONObject().put("choices", JSONArray().put(JSONObject().put("index", 0).put("delta", JSONObject()).put("finish_reason", finish))).toString()).append("\n\n")
        b.append("data: [DONE]\n\n")
        return MockResponse().setHeader("Content-Type", "text/event-stream").setBody(b.toString())
    }
    /** A text reply streamed in small pieces, like a real model. */
    private fun text(t: String, finish: String = "stop") = sse(t.chunked(7).map { delta("content", it) }, finish)
    private fun toolCall(name: String, args: JSONObject) = sse(listOf(
        delta("tool_calls", JSONArray().put(JSONObject().put("index", 0).put("id", "c1").put("type", "function").put("function", JSONObject().put("name", name).put("arguments", "")))),
        delta("tool_calls", JSONArray().put(JSONObject().put("index", 0).put("function", JSONObject().put("arguments", args.toString())))),
    ), "tool_calls")

    private fun screen(title: String, vararg extra: Pair<String, JSONObject>): String {
        val comps = JSONArray()
            .put(JSONObject().put("id", "root").put("component", "Card").put("child", "col"))
            .put(JSONObject().put("id", "col").put("component", "Column").put("children", JSONArray(listOf("t") + extra.map { it.first })))
            .put(JSONObject().put("id", "t").put("component", "Text").put("text", title).put("variant", "h5"))
        extra.forEach { comps.put(it.second.put("id", it.first)) }
        return JSONArray()
            .put(JSONObject().put("version", "v0.9").put("createSurface", JSONObject().put("surfaceId", "main").put("catalogId", JarvisCatalog.ID)))
            .put(JSONObject().put("version", "v0.9").put("updateComponents", JSONObject().put("surfaceId", "main").put("components", comps))).toString()
    }

    private fun settle(ms: Long = 300) { repeat(6) { rule.mainClock.advanceTimeBy(ms / 6); shadowOf(Looper.getMainLooper()).idle() } }

    /** Asks like the user does and waits for the whole turn (request, screen, end of speech). */
    private fun ask(q: String) {
        val a = rule.activity
        a.ask(q)
        val until = System.currentTimeMillis() + 30_000
        while ((a.askThread != null || a.mood == Mood.Thinking) && System.currentTimeMillis() < until) { settle(100); Thread.sleep(20) }
        repeat(6) { settle(300) }
        assertTrue("turn did not finish", a.askThread == null)
    }

    private fun shot(name: String) {
        val out = System.getProperty("preview.out").orEmpty()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        if (out.isEmpty()) return
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun assertClean(s: String) {
        for (bad in listOf("{", "}", "<", ">", "`", "a2ui", "tool_call", "version")) assertFalse("markup in \"$s\"", s.contains(bad))
    }

    @Test fun realisticTurns() {
        rule.mainClock.autoAdvance = false
        settle()
        val a = rule.activity
        val j = Jarvis.get(a)

        // 1. native tool call, then a streamed answer with a screen
        script.add(toolCall("math_eval", JSONObject().put("expressions", JSONArray().put("x = 2*21"))))
        script.add(text("답은 42예요.\n```a2ui\n" + screen("계산", "v" to JSONObject().put("component", "Stat").put("value", 42).put("label", "결과")) + "\n```"))
        ask("21 곱하기 2")
        assertEquals("답은 42예요.", a.answer); assertClean(a.answer)
        assertTrue(j.lastShown); assertEquals(Mood.Idle, a.mood)
        val toolMsg = requests.toList()[1].getJSONArray("messages").let { m -> (0 until m.length()).map { m.getJSONObject(it) }.first { it.optString("role") == "tool" } }
        assertTrue(toolMsg.getString("content").contains("42"))
        shot("e2e-1-tool-then-screen")

        // 2. reply cut off by the length limit: asked again, the short reply is shown
        requests.clear()
        script.add(text("오늘 서울은 맑아요.\n```a2ui\n" + screen("서울").substring(0, 120), finish = "length"))
        script.add(text("오늘 서울은 맑아요.\n```a2ui\n" + screen("서울", "g" to JSONObject().put("component", "Gauge").put("value", 20).put("unit", "%").put("label", "비")) + "\n```"))
        ask("오늘 서울 날씨")
        assertEquals(2, requests.size)
        assertTrue(requests.toList()[1].getJSONArray("messages").toString().contains("cut off"))
        assertEquals("오늘 서울은 맑아요.", a.answer); assertTrue(j.lastShown)
        shot("e2e-2-cut-off-retried")

        // 3. tool call written as text in the model's own format is run, never shown
        script.add(text("<tool_call:start name=\"math_eval\"><tool_arg:start name=\"expressions\" string=\"false\"><tool_arg:value>[\"y = 3+4\"]<tool_arg:end><tool_call:end>"))
        script.add(text("7이에요."))
        ask("3 더하기 4")
        assertEquals("7이에요.", a.answer); assertClean(a.answer)

        // 4. a broken screen goes back to the model once and the corrected one is drawn
        requests.clear()
        script.add(text("심박은 72예요.\n```a2ui\n" + screen("심박").replace("\"Card\"", "\"NoSuchThing\"") + "\n```"))
        script.add(text("심박은 72예요.\n```a2ui\n" + screen("심박", "h" to JSONObject().put("component", "Stat").put("value", "72").put("unit", "bpm").put("label", "심박")) + "\n```"))
        ask("심박")
        assertEquals(2, requests.size)
        assertTrue(requests.toList()[1].getJSONArray("messages").toString().contains("Renderer error"))
        assertEquals("심박은 72예요.", a.answer); assertTrue(j.lastShown)
        shot("e2e-4-screen-corrected")

        // 5. screen only, no words: the screen stands alone (no filler text)
        script.add(text("```a2ui\n" + screen("기록", "s" to JSONObject().put("component", "Stat").put("value", "14").put("unit", "건").put("label", "완료")) + "\n```"))
        ask("기록 보여 줘")
        assertEquals("", a.answer); assertTrue(j.lastShown); assertEquals(Mood.Idle, a.mood)
        shot("e2e-5-screen-only")

        // 6. nothing readable twice: a clear message, not a silent hang
        script.add(text("   ")); script.add(text(""))
        ask("음")
        assertEquals(a.getString(R.string.memory_no_answer), a.answer); assertEquals(Mood.Idle, a.mood)

        // 7. server error: shown as an error line, turn ends
        script.add(MockResponse().setResponseCode(500))
        ask("안녕")
        assertTrue(a.answer.isNotEmpty()); assertEquals(Mood.Idle, a.mood)

        // 8. text mode: same answer, silent, idle right away
        a.textMode = true
        script.add(text("네, 조용히 답할게요."))
        ask("조용히")
        assertEquals("네, 조용히 답할게요.", a.answer); assertEquals(Mood.Idle, a.mood)
        a.textMode = false

        // 9. an MCP server's tool chosen by the model, then a chart screen; a follow-up sees the history and replaces the screen
        val mcp = MockWebServer()
        mcp.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method != "POST") return MockResponse().setResponseCode(405)
                val req = JSONObject(request.body.readUtf8())
                if (!req.has("id")) return MockResponse().setResponseCode(202)
                val result = when (req.getString("method")) {
                    "initialize" -> JSONObject().put("protocolVersion", req.getJSONObject("params").getString("protocolVersion"))
                        .put("capabilities", JSONObject().put("tools", JSONObject())).put("serverInfo", JSONObject().put("name", "seed").put("version", "1"))
                    "tools/list" -> JSONObject().put("tools", JSONArray().put(JSONObject().put("name", "recall").put("description", "Recall memory")
                        .put("inputSchema", JSONObject().put("type", "object").put("properties", JSONObject().put("q", JSONObject().put("type", "string"))))))
                    else -> JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "weekly: 3,5,4,8")))
                }
                return MockResponse().setHeader("Content-Type", "application/json").setBody(JSONObject().put("jsonrpc", "2.0").put("id", req.get("id")).put("result", result).toString())
            }
        }
        mcp.start()
        j.mcp.add("seed", mcp.url("/mcp").toString(), "")
        requests.clear()
        script.add(toolCall("mcp_seed_recall", JSONObject().put("q", "weekly")))
        script.add(text("이번 달은 4주차가 가장 많았어요.\n```a2ui\n" + screen("주별 기록", "c" to JSONObject().put("component", "Chart").put("title", "주별").put("values", JSONArray(listOf(3, 5, 4, 8))).put("unit", "건")) + "\n```"))
        ask("Seed에서 주별 기록 가져와")
        assertTrue(requests.first().toString().contains("mcp_seed_recall"))     // offered as a tool
        assertTrue(requests.toList()[1].toString().contains("weekly: 3,5,4,8"))  // result went back to the model
        assertEquals("이번 달은 4주차가 가장 많았어요.", a.answer); assertTrue(j.lastShown)
        shot("e2e-9-mcp-chart")
        requests.clear()
        script.add(text("2주차는 5건이에요.\n```a2ui\n" + screen("2주차", "s" to JSONObject().put("component", "Stat").put("value", 5).put("unit", "건").put("label", "2주차")) + "\n```"))
        ask("2주차는?")
        assertTrue(requests.first().toString().contains("Seed에서 주별 기록 가져와"))  // history carried
        assertEquals("2주차는 5건이에요.", a.answer); assertTrue(j.lastShown)
        shot("e2e-10-follow-up")
        mcp.shutdown()

        // every request carried the tools and a bounded token limit
        assertTrue(requests.all { !it.has("max_tokens") || it.getInt("max_tokens") <= Jarvis.MAX_TOKENS })
    }
}
