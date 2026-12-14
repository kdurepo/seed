package app.s.wear

import android.graphics.Bitmap
import android.os.Looper
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.swipeDown
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest

/**
 * Renders the real MemoryActivity off-device (Robolectric native graphics) on a 450 px round watch
 * and checks that A2UI messages from Jarvis are accepted by the official renderer.
 * Set -Dpreview.out=/dir to also write PNG stills.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w225dp-h225dp-round-xhdpi")
class MemoryPreviewTest {
    @get:Rule val rule = createAndroidComposeRule<MemoryActivity>()

    private fun settle(ms: Long = 600) {
        repeat(6) { rule.mainClock.advanceTimeBy(ms / 6); shadowOf(Looper.getMainLooper()).idle() }
    }

    private fun shot(name: String) {
        val out = System.getProperty("preview.out").orEmpty()
        val bmp = rule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue(bmp.width > 0)
        if (out.isEmpty()) return
        File(out).mkdirs()
        File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun msg(kind: String, body: JSONObject) = JSONObject().put("version", "v0.9").put(kind, body)
    private fun c(id: String, type: String, vararg kv: Pair<String, Any>) = JSONObject().put("id", id).put("component", type).also { o -> kv.forEach { o.put(it.first, it.second) } }
    private fun arr(vararg s: String) = JSONArray(s.toList())

    private fun showOnScreen(a: JSONArray) {
        var err: String? = "pending"
        val act = rule.activity
        val t = Thread { err = act.show(a) }
        t.start()
        while (t.isAlive) { settle(100); Thread.sleep(50) }
        assertNull(err, err)
        settle(1200)
    }

    @Test fun previews() {
        rule.mainClock.autoAdvance = false
        settle()
        shot("01-launch-light")

        val a = rule.activity
        a.mood = Mood.Listening
        a.heard = "내 위치 주변 위성으로 확대해서 분석해 줘"
        a.level = .7f
        settle(450)
        shot("02-listening")

        a.mood = Mood.Thinking
        a.plan.add(MemoryActivity.PlanRow("location_get", a.getString(R.string.tool_location_get).removeSuffix(a.getString(R.string.plan_busy_suffix)), "37.556 N 126.910 E", true))
        a.plan.add(MemoryActivity.PlanRow("image_analyze", a.getString(R.string.tool_image_analyze).removeSuffix(a.getString(R.string.plan_busy_suffix)), "녹지와 건물", true))
        a.plan.add(MemoryActivity.PlanRow("math_eval", a.getString(R.string.tool_math_eval).removeSuffix(a.getString(R.string.plan_busy_suffix)), "ground resolution", false))
        a.plan.add(MemoryActivity.PlanRow("show_ui", a.getString(R.string.plan_build_screen), "", false))
        settle(450)
        shot("02b-work-plan")
        a.plan.clear(); a.mood = Mood.Idle; a.step = ""; a.heard = ""
        rule.activity.mood = Mood.Idle; rule.activity.step = ""

        rule.activity.showSettings = true
        settle()
        settle()
        shot("03-llm-settings")
        rule.activity.showSettings = false
        settle()

        // sessions: two saved conversations
        val j = Jarvis.get(rule.activity)
        j.sessionTitle = "내 몸 전기신호 분석"; j.history.put(JSONObject().put("role", "user").put("content", "a")).put(JSONObject().put("role", "assistant").put("content", "b")); j.saveSession()
        Thread.sleep(5)
        j.newSession(); j.sessionTitle = "오늘 서울 날씨"; j.history.put(JSONObject().put("role", "user").put("content", "a")).put(JSONObject().put("role", "assistant").put("content", "b")); j.saveSession()
        rule.activity.showMenu = true
        settle(); settle()
        shot("03b-menu")
        rule.activity.showMenu = false
        rule.activity.showSessions = true
        settle(); settle()
        shot("03c-sessions")
        rule.activity.showSessions = false
        settle()

        // A screen Jarvis composes for "내 몸 전기신호 보여 줘": KCL + volume conduction result, bound data, chart, live body, follow-up action.
        val ecg = JSONArray()
        for (i in 0 until 90) {
            val p = (i % 30) / 30.0
            fun g(c: Double, w: Double, a: Double) = a * Math.exp(-(p - c) * (p - c) / (2 * w * w))
            ecg.put(Math.round((g(0.18, 0.03, 0.12) - g(0.30, 0.008, 0.15) + g(0.33, 0.012, 1.1) - g(0.36, 0.01, 0.25) + g(0.62, 0.05, 0.3)) * 1000) / 1000.0)
        }
        showOnScreen(JSONArray()
            .put(msg("createSurface", JSONObject().put("surfaceId", "main").put("catalogId", JarvisCatalog.ID)))
            .put(msg("updateComponents", JSONObject().put("surfaceId", "main").put("components", JSONArray()
                .put(c("root", "Column", "children" to arr("body", "card"), "align" to "center"))
                .put(c("body", "Body3D", "layer" to 1, "label" to "전기장 복원"))
                .put(c("card", "Card", "child" to "col"))
                .put(c("col", "Column", "children" to arr("title", "vals", "div", "chart", "again"), "align" to "center"))
                .put(c("title", "Text", "text" to "전신 전기 신호", "variant" to "h5"))
                .put(c("vals", "Row", "children" to arr("hr", "conf"), "justify" to "spaceAround", "align" to "center"))
                .put(c("hr", "Stat", "value" to JSONObject().put("path", "/hr"), "unit" to "bpm", "label" to "심박", "trend" to "down"))
                .put(c("conf", "Gauge", "value" to JSONObject().put("path", "/conf"), "unit" to "%", "label" to "복원", "tone" to "green"))
                .put(c("div", "Divider"))
                .put(c("chart", "Chart", "title" to "손목 ECG", "values" to JSONObject().put("path", "/ecg"), "unit" to "mV", "xLabel" to "3 s"))
                .put(c("againText", "Text", "text" to "다시 측정"))
                .put(c("again", "Button", "child" to "againText", "variant" to "primary", "action" to JSONObject().put("event", JSONObject().put("name", "remeasure"))))
            )))
            .put(msg("updateDataModel", JSONObject().put("surfaceId", "main").put("value", JSONObject().put("hr", "72").put("conf", 64).put("ecg", ecg)))))
        rule.activity.answer = "심박 72, 전신 전기장 복원 64%예요."
        settle()
        shot("04-dynamic-body-signal")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * .85f, endY = top + 10f, durationMillis = 300) }
        settle(800)
        shot("04b-dynamic-body-signal-scrolled")

        // Same engine, different request ("오늘 서울 비 와?"): web search result drawn as a new screen.
        showOnScreen(JSONArray()
            .put(msg("updateComponents", JSONObject().put("surfaceId", "main").put("components", JSONArray()
                .put(c("root", "Card", "child" to "col"))
                .put(c("col", "Column", "children" to arr("t", "rainRow", "div", "temps", "src"), "align" to "center"))
                .put(c("t", "Text", "text" to "서울 · 오늘", "variant" to "h5"))
                .put(c("rainRow", "Row", "children" to arr("ic", "rainCol"), "align" to "center"))
                .put(c("ic", "Icon", "name" to "notifications"))
                .put(c("rainCol", "Column", "children" to arr("rain", "rainL")))
                .put(c("rain", "Text", "text" to "70%", "variant" to "h1"))
                .put(c("rainL", "Text", "text" to "오후 3시부터 비", "variant" to "caption"))
                .put(c("div", "Divider"))
                .put(c("temps", "Chart", "title" to "기온", "values" to JSONArray(listOf(3, 5, 7, 8, 7, 5, 4)), "values2" to JSONArray(listOf(1, 2, 4, 6, 5, 3, 2)), "band" to JSONArray(listOf(4, 7)), "unit" to "°C", "xLabel" to "09–21시"))
                .put(c("src", "Text", "text" to "웹 검색 3곳 종합", "variant" to "caption"))
            ))))
        rule.activity.answer = "오후 3시부터 비가 와요. 우산 챙기세요."
        settle()
        repeat(3) { rule.onRoot().performTouchInput { swipeDown(startY = top + 10f, endY = bottom * .9f, durationMillis = 200) }; settle(400) }
        shot("05-dynamic-web")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * .85f, endY = top + 10f, durationMillis = 300) }
        settle(800)
        shot("05b-dynamic-web-scrolled")

        // A real-shaped model reply (json fence, no createSurface, no root) goes through Jarvis.parse into the HUD.
        rule.activity.runOnUiThread { }
        showOnScreen(JSONArray().put(msg("deleteSurface", JSONObject().put("surfaceId", "main"))))
        val reply = Jarvis.parse("지금 심박은 72, 산소포화도는 98%예요. 안정적이에요.\n```json\n[" +
            "{\"id\":\"card\",\"component\":\"Card\",\"child\":\"col\"}," +
            "{\"id\":\"col\",\"component\":\"Column\",\"children\":[\"t\",\"row\",\"ch\"],\"align\":\"center\"}," +
            "{\"id\":\"t\",\"component\":\"Text\",\"text\":\"지금 상태\",\"variant\":\"h5\"}," +
            "{\"id\":\"row\",\"component\":\"Row\",\"children\":[\"hr\",\"o2\"],\"justify\":\"spaceAround\"}," +
            "{\"id\":\"hr\",\"component\":\"Stat\",\"label\":\"심박\",\"value\":72,\"unit\":\"bpm\",\"trend\":\"flat\"}," +
            "{\"id\":\"o2\",\"component\":\"Gauge\",\"label\":\"SpO2\",\"value\":98,\"min\":80,\"max\":100,\"unit\":\"%\",\"tone\":\"green\"}," +
            "{\"id\":\"ch\",\"component\":\"Chart\",\"title\":\"최근 10분 심박\",\"values\":[70,71,74,73,72,75,72,71,72,72],\"unit\":\"bpm\",\"xLabel\":\"10분\"}]\n```")
        assertEquals("지금 심박은 72, 산소포화도는 98%예요. 안정적이에요.", reply.say)
        rule.activity.answer = reply.say
        showOnScreen(reply.ui!!)
        shot("06-llm-reply")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * .85f, endY = top + 10f, durationMillis = 300) }
        settle(800)
        shot("06b-llm-reply-scrolled")

        // A renderer error goes back to Jarvis for self-correction.
        val bad = rule.activity.show(JSONArray().put(msg("updateComponents", JSONObject().put("surfaceId", "nope").put("components", JSONArray().put(c("root", "Text", "text" to "x"))))))
        println("renderer feedback for a bad message: $bad")
    }

    /** A minimal Streamable-HTTP MCP server with three tools, standing in for the user's own server. */
    private fun fakeMcp(): MockWebServer {
        val srv = MockWebServer()
        srv.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                if (request.method != "POST") return MockResponse().setResponseCode(405)
                val req = JSONObject(request.body.readUtf8())
                if (!req.has("id")) return MockResponse().setResponseCode(202)
                val schema = JSONObject().put("type", "object").put("properties", JSONObject().put("goal", JSONObject().put("type", "string")))
                val result = when (req.getString("method")) {
                    "initialize" -> JSONObject().put("protocolVersion", req.getJSONObject("params").getString("protocolVersion"))
                        .put("capabilities", JSONObject().put("tools", JSONObject())).put("serverInfo", JSONObject().put("name", "seed").put("version", "1"))
                    "tools/list" -> JSONObject().put("tools", JSONArray()
                        .put(JSONObject().put("name", "run").put("description", "Split a goal into parallel sub-agent tasks").put("inputSchema", schema))
                        .put(JSONObject().put("name", "chart").put("description", "Chart from words").put("inputSchema", schema))
                        .put(JSONObject().put("name", "recall").put("description", "Recall hashed memory").put("inputSchema", schema)))
                    else -> JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", "ok")))
                }
                return MockResponse().setHeader("Content-Type", "application/json")
                    .setBody(JSONObject().put("jsonrpc", "2.0").put("id", req.get("id")).put("result", result).toString())
            }
        }
        srv.start()
        return srv
    }

    private fun card(title: String, vararg body: JSONObject): JSONArray {
        val ids = body.map { it.getString("id") }.filter { !it.startsWith("_") }
        val list = JSONArray().put(c("root", "Card", "child" to "col")).put(c("col", "Column", "children" to JSONArray(listOf("t") + ids), "align" to "center"))
            .put(c("t", "Text", "text" to title, "variant" to "h5"))
        body.forEach { list.put(it.put("id", it.getString("id").removePrefix("_"))) }
        return JSONArray().put(msg("updateComponents", JSONObject().put("surfaceId", "main").put("components", list)))
    }

    private fun scene(a: MemoryActivity, name: String, heard: String, steps: List<Pair<String, String>>, screen: JSONArray, answer: String) {
        a.answer = ""; a.mood = Mood.Thinking; a.heard = heard
        steps.forEachIndexed { i, (label, detail) -> a.plan.add(MemoryActivity.PlanRow("t$i", label, detail, i < steps.size - 1)) }
        settle(450)
        shot("$name-a-plan")
        a.plan.clear(); a.mood = Mood.Idle; a.step = ""; a.heard = ""
        showOnScreen(screen)
        a.answer = answer
        settle()
        repeat(3) { rule.onRoot().performTouchInput { swipeDown(startY = top + 10f, endY = bottom * .9f, durationMillis = 200) }; settle(400) }
        shot("$name-b-screen")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * .85f, endY = top + 10f, durationMillis = 300) }
        settle(800)
        shot("$name-c-scrolled")
    }

    @Test fun scenarios() {
        rule.mainClock.autoAdvance = false
        settle()
        val a = rule.activity
        val j = Jarvis.get(a)
        a.textMode = true; settle(); shot("17-text-mode-launch"); a.textMode = false
        fun lbl(id: Int, vararg f: Any) = a.getString(id, *f).removeSuffix(a.getString(R.string.plan_busy_suffix))
        showOnScreen(JSONArray().put(msg("createSurface", JSONObject().put("surfaceId", "main").put("catalogId", JarvisCatalog.ID))).put(msg("updateComponents", JSONObject().put("surfaceId", "main").put("components", JSONArray().put(c("root", "Text", "text" to ""))))))

        // MCP: connect the user's server from the menu, then its tools are part of every request.
        val srv = fakeMcp()
        assertEquals(3, j.mcp.add("seed", srv.url("/mcp").toString(), "token"))
        a.showMenu = true; settle(); settle(); shot("10-menu-mcp"); a.showMenu = false
        a.showMcp = true; settle(); settle(); shot("11-mcp-panel"); a.showMcp = false; settle()
        a.textMode = true
        a.showMenu = true; settle(); settle(); shot("16-menu-text-mode"); a.showMenu = false; settle()
        a.showTyping = true; settle(); settle(); shot("18-text-mode-input"); a.showTyping = false
        a.textMode = false; settle()

        // 1. KCL as a virtual sensor
        scene(a, "12-kcl", "회로에서 안 잰 전류 계산해 줘",
            listOf(lbl(R.string.tool_knowledge_search) to "키르히호프 전류", lbl(R.string.tool_math_eval) to "ΣI = 0", a.getString(R.string.plan_build_screen) to ""),
            card("키르히호프 전류 · 가상 센서",
                c("eq", "Text", "text" to "ΣI = 0  →  I₃ = −(I₁ + I₂)", "variant" to "caption"),
                c("row", "Row", "children" to arr("v", "i1"), "justify" to "spaceAround", "align" to "center"),
                c("_v", "Stat", "value" to "3.33", "unit" to "V", "label" to "마디 전압"),
                c("_i1", "Stat", "value" to "1.67", "unit" to "mA", "label" to "I₁ (측정)"),
                c("row2", "Row", "children" to arr("i3", "res"), "justify" to "spaceAround", "align" to "center"),
                c("_i3", "Stat", "value" to "−1.67", "unit" to "mA", "label" to "I₃ (가상)", "trend" to "down"),
                c("_res", "Gauge", "value" to 100, "unit" to "%", "label" to "보존", "tone" to "green"),
                c("src", "Text", "text" to "지식 팩: 키르히호프 전류 법칙 · 가정: 준정적", "variant" to "caption")),
            "측정 못 한 가지 전류는 마이너스 1.67 밀리암페어예요. 전류 합이 0으로 맞아요.")

        // 2. Kirchhoff–Helmholtz: field at a point nobody measured, from a ring of microphones
        val field = JSONArray(); val near = JSONArray()
        for (i in 0 until 40) { val x = 0.2 + i * 0.05; field.put(Math.round(1000 * Math.abs(Math.cos(18.32 * x)) / (4 * Math.PI * x)) / 1000.0); near.put(Math.round(1000 / (4 * Math.PI * x)) / 1000.0) }
        scene(a, "13-kh", "마이크로 잰 소리로 방 가운데 소리 크기 알려 줘",
            listOf(lbl(R.string.tool_knowledge_search) to "키르히호프-헬름홀츠", lbl(R.string.tool_sensors_read) to "마이크 5초", lbl(R.string.tool_math_eval) to "∮[G∂p/∂n − p∂G/∂n]dS", a.getString(R.string.plan_build_screen) to ""),
            card("키르히호프-헬름홀츠 재구성",
                c("eq", "Text", "text" to "p(r) = ∮ [G ∂p/∂n − p ∂G/∂n] dS", "variant" to "caption"),
                c("chart", "Chart", "title" to "|p| 거리별 (1 kHz)", "values" to field, "values2" to near, "unit" to "Pa", "xLabel" to "0.2–2.2 m"),
                c("row", "Row", "children" to arr("k", "spl"), "justify" to "spaceAround", "align" to "center"),
                c("_k", "Stat", "value" to "18.3", "unit" to "rad/m", "label" to "파수 k"),
                c("_spl", "Stat", "value" to "62", "unit" to "dB", "label" to "중앙 (가상)"),
                c("conf", "Gauge", "value" to 71, "unit" to "%", "label" to "면 샘플 충분도", "tone" to "amber")),
            "방 가운데는 약 62 데시벨로 추정돼요. 마이크 간격이 넓어서 신뢰도는 71퍼센트예요.")

        // 3. Virtual sensor: Kalman fusion of PPG and ECG heart rate
        val zPpg = JSONArray(); val est = JSONArray()
        var x = 70.0; var p = 4.0
        for (i in 0 until 40) { val z = 71 + 3 * Math.sin(i / 4.0) + (if (i % 7 == 0) 6 else 0) - (if (i % 5 == 0) 3 else 0); zPpg.put(z); p += 0.5; val k = p / (p + 6); x += k * (z - x); p *= (1 - k); est.put(Math.round(x * 10) / 10.0) }
        scene(a, "14-kalman", "움직이는 중에도 심박 정확하게 보여 줘",
            listOf(lbl(R.string.tool_sensors_read) to "PPG, ECG, 가속도", lbl(R.string.tool_knowledge_search) to "칼만 필터", lbl(R.string.tool_math_eval) to "K = P⁻/(P⁻+R)", a.getString(R.string.plan_build_screen) to ""),
            card("가상 센서 · 심박 융합",
                c("row", "Row", "children" to arr("hr", "conf"), "justify" to "spaceAround", "align" to "center"),
                c("_hr", "Stat", "value" to "72 ± 1.8", "unit" to "bpm", "label" to "추정 심박"),
                c("_conf", "Gauge", "value" to 82, "unit" to "%", "label" to "신뢰", "tone" to "green"),
                c("chart", "Chart", "title" to "측정(PPG) vs 추정", "values" to zPpg, "values2" to est, "band" to JSONArray(listOf(68, 76)), "unit" to "bpm", "xLabel" to "40 s"),
                c("src", "Text", "text" to "칼만 1차 · Q 0.5 · R 6 · 움직임 구간 가중치 낮춤", "variant" to "caption")),
            "움직임 잡음을 걸러서 심박은 분당 72회 정도예요.")

        // 4. MCP tool inside a request
        val sales = JSONArray(listOf(10, 25, 18, 30, 42, 38))
        scene(a, "15-mcp", "Seed에게 이번 달 일정 정리하고 차트로 보여 줘",
            listOf(lbl(R.string.tool_mcp, "run") to "seed 서버 · 하위 에이전트 3개", lbl(R.string.tool_mcp, "chart") to "seed 서버", a.getString(R.string.plan_build_screen) to ""),
            card("Seed · 이번 달 정리",
                c("row", "Row", "children" to arr("done", "left"), "justify" to "spaceAround", "align" to "center"),
                c("_done", "Stat", "value" to "14", "unit" to "건", "label" to "완료"),
                c("_left", "Gauge", "value" to 64, "unit" to "%", "label" to "진행", "tone" to "cyan"),
                c("chart", "Chart", "title" to "주별 처리량", "values" to sales, "unit" to "건", "xLabel" to "1–6주"),
                c("src", "Text", "text" to "MCP · seed.run → seed.chart", "variant" to "caption")),
            "이번 달 일정 22건 중 14건을 마쳤어요. 5주차가 가장 바빴어요.")
        srv.shutdown()
    }

    private fun btn(id: String, label: String, primary: Boolean = false) = listOf(
        c(id, "Button", "child" to "${id}T", "variant" to (if (primary) "primary" else "borderless"), "action" to JSONObject().put("event", JSONObject().put("name", id))),
        c("${id}T", "Text", "text" to label))

    private fun domain(a: MemoryActivity, name: String, answer: String, title: String, ids: List<String>, comps: List<JSONObject>, top: JSONObject? = null) {
        val list = JSONArray()
        val rootKids = if (top != null) arr(top.getString("id"), "card") else arr("card")
        list.put(c("root", "Column", "children" to rootKids, "align" to "center"))
        if (top != null) list.put(top)
        list.put(c("card", "Card", "child" to "col")).put(c("col", "Column", "children" to JSONArray(listOf("t") + ids), "align" to "center"))
            .put(c("t", "Text", "text" to title, "variant" to "h5"))
        comps.forEach { list.put(it) }
        showOnScreen(JSONArray().put(msg("deleteSurface", JSONObject().put("surfaceId", "main")))
            .put(msg("createSurface", JSONObject().put("surfaceId", "main").put("catalogId", JarvisCatalog.ID)))
            .put(msg("updateComponents", JSONObject().put("surfaceId", "main").put("components", list))))
        a.answer = answer; a.mood = Mood.Idle
        settle()
        repeat(3) { rule.onRoot().performTouchInput { swipeDown(startY = this.top + 10f, endY = bottom * .9f, durationMillis = 200) }; settle(400) }
        shot("$name-a")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * .7f, endY = bottom * .3f, durationMillis = 400) }
        settle(800)
        shot("$name-m")
        rule.onRoot().performTouchInput { swipeUp(startY = bottom * .85f, endY = this.top + 10f, durationMillis = 300) }
        settle(800)
        shot("$name-b")
    }

    @Test fun domains() {
        rule.mainClock.autoAdvance = false
        settle()
        val a = rule.activity
        showOnScreen(JSONArray().put(msg("createSurface", JSONObject().put("surfaceId", "main").put("catalogId", JarvisCatalog.ID)))
            .put(msg("updateComponents", JSONObject().put("surfaceId", "main").put("components", JSONArray().put(c("root", "Text", "text" to ""))))))
        fun row(id: String, vararg kids: String) = c(id, "Row", "children" to arr(*kids), "justify" to "spaceAround", "align" to "center")

        domain(a, "20-health-3d", "심박 72, 산소포화도 97%로 안정적이에요.", "심장·혈류", listOf("r"),
            listOf(row("r", "hr", "o2"), c("hr", "Stat", "value" to "72", "unit" to "bpm", "label" to "심박"), c("o2", "Gauge", "value" to 97, "min" to 80, "unit" to "%", "label" to "SpO₂", "tone" to "green")),
            top = c("body", "Body3D", "layer" to 2, "label" to "혈류"))
        domain(a, "21-fitness-3d", "오늘 8,432걸음, 목표의 84%예요.", "오늘 활동", listOf("r", "c"),
            listOf(row("r", "st", "g"), c("st", "Stat", "value" to "8,432", "label" to "걸음"), c("g", "Gauge", "value" to 84, "unit" to "%", "label" to "목표"),
                c("c", "Chart", "title" to "시간대별 걸음", "values" to JSONArray(listOf(0, 0, 120, 900, 1500, 600, 800, 1900, 1200, 700, 500, 192)), "unit" to "걸음", "xLabel" to "0–24시")),
            top = c("body", "Body3D", "layer" to 0, "label" to "자세"))
        domain(a, "22-sleep", "어젯밤 7시간 12분 잤고 깊은 잠은 1시간 40분이에요.", "수면", listOf("r", "c"),
            listOf(row("r", "tot", "deep"), c("tot", "Stat", "value" to "7:12", "unit" to "h", "label" to "전체"), c("deep", "Stat", "value" to "1:40", "unit" to "h", "label" to "깊은 잠"),
                c("c", "Chart", "title" to "수면 깊이", "values" to JSONArray(listOf(1, 2, 3, 3, 2, 1, 2, 3, 2, 1, 1, 2, 1, 0)), "xLabel" to "23–06시")))
        domain(a, "23-finance", "삼성전자는 71,200원, 어제보다 1.8% 올랐어요.", "삼성전자", listOf("r", "c"),
            listOf(row("r", "p", "d"), c("p", "Stat", "value" to "71,200", "unit" to "원", "label" to "현재가", "trend" to "up"), c("d", "Stat", "value" to "+1.8", "unit" to "%", "label" to "전일 대비", "tone" to "green"),
                c("c", "Chart", "title" to "5일", "values" to JSONArray(listOf(69800, 70100, 69500, 69950, 71200)), "unit" to "원")))
        domain(a, "24-weather", "오후 3시부터 비가 와요. 우산 챙기세요.", "서울 · 오늘", listOf("r", "c"),
            listOf(row("r", "tmp", "rain"), c("tmp", "Stat", "value" to "8", "unit" to "°C", "label" to "지금"), c("rain", "Gauge", "value" to 70, "unit" to "%", "label" to "강수", "tone" to "cyan"),
                c("c", "Chart", "title" to "기온", "values" to JSONArray(listOf(3, 5, 7, 8, 7, 5, 4)), "unit" to "°C", "xLabel" to "09–21시")))
        domain(a, "25-transit", "472번 버스가 3분 뒤에 와요.", "가까운 정류장", listOf("r", "info") + listOf("go"),
            listOf(row("r", "bus", "min"), c("bus", "Stat", "value" to "472", "label" to "버스"), c("min", "Stat", "value" to "3", "unit" to "분", "label" to "도착", "tone" to "amber"),
                c("info", "Text", "text" to "신촌오거리 · 2정거장 전", "variant" to "caption")) + btn("go", "길 안내", true))
        domain(a, "26-home", "거실은 23도, 습도 45%예요.", "거실", listOf("r", "acts"),
            listOf(row("r", "t", "h"), c("t", "Gauge", "value" to 23, "min" to 10, "max" to 35, "unit" to "°", "label" to "온도", "tone" to "amber"), c("h", "Gauge", "value" to 45, "unit" to "%", "label" to "습도"),
                row("acts", "on", "off")) + btn("on", "에어컨 켜기", true) + btn("off", "끄기"))
        domain(a, "27-study", "오늘의 단어예요.", "오늘의 단어", listOf("w", "m", "ex", "acts"),
            listOf(c("w", "Text", "text" to "serendipity", "variant" to "h2"), c("m", "Text", "text" to "뜻밖의 행운"), c("ex", "Text", "text" to "Finding this café was pure serendipity.", "variant" to "caption"),
                row("acts", "k", "n")) + btn("k", "알아요", true) + btn("n", "다시 볼게요"))
        domain(a, "28-cooking", "파스타 삶는 중이에요. 8분 30초 남았어요.", "파스타 타이머", listOf("r", "acts"),
            listOf(row("r", "t", "g"), c("t", "Stat", "value" to "8:30", "label" to "남은 시간"), c("g", "Gauge", "value" to 15, "unit" to "%", "label" to "진행", "tone" to "amber"),
                row("acts", "p", "x")) + btn("p", "일시정지") + btn("x", "취소"))
        domain(a, "29-news", "오늘 IT 뉴스 세 가지예요.", "오늘 IT 뉴스", listOf("n1", "n1c", "d1", "n2", "n2c", "d2", "n3", "n3c"),
            listOf(c("n1", "Text", "text" to "새 웨어러블 칩 공개"), c("n1c", "Text", "text" to "전력 30% 절감", "variant" to "caption"), c("d1", "Divider"),
                c("n2", "Text", "text" to "AI 비서 표준 발표"), c("n2c", "Text", "text" to "기기 간 연동 쉬워져", "variant" to "caption"), c("d2", "Divider"),
                c("n3", "Text", "text" to "배터리 신기술"), c("n3c", "Text", "text" to "충전 10분에 80%", "variant" to "caption")))
        domain(a, "30-physics-3d", "몸 전기 신호가 정상 범위예요.", "전신 전기장", listOf("r"),
            listOf(row("r", "v", "q"), c("v", "Stat", "value" to "1.1", "unit" to "mV", "label" to "R파"), c("q", "Gauge", "value" to 88, "unit" to "%", "label" to "신호 품질", "tone" to "green")),
            top = c("body", "Body3D", "layer" to 1, "label" to "전기장"))
    }

    /** Real Sentinel-2 crops passed in with -Dsat.wide and -Dsat.zoom (skipped without them). */
    @Test fun satellite() {
        val wide = System.getProperty("sat.wide").orEmpty(); val zoom = System.getProperty("sat.zoom").orEmpty()
        if (wide.isEmpty() || zoom.isEmpty()) return
        fun uri(f: String) = "data:image/jpeg;base64," + java.util.Base64.getEncoder().encodeToString(File(f).readBytes())
        rule.mainClock.autoAdvance = false
        settle()
        val a = rule.activity
        a.mood = Mood.Thinking; a.heard = "내 위치 주변 위성으로 확대해서 분석해 줘"
        fun lbl(id: Int) = a.getString(id).removeSuffix(a.getString(R.string.plan_busy_suffix))
        listOf(lbl(R.string.tool_location_get) to "37.533 N 126.991 E · 용산", lbl(R.string.tool_web_search) to "Sentinel-2 위성 영상",
            lbl(R.string.tool_image_analyze) to "녹지·수면·시가지", a.getString(R.string.plan_build_screen) to "")
            .forEachIndexed { i, (l, d) -> a.plan.add(MemoryActivity.PlanRow("t$i", l, d, i < 3)) }
        settle(450); shot("40-sat-plan")
        a.plan.clear(); a.mood = Mood.Idle; a.heard = ""
        fun row(id: String, vararg kids: String) = c(id, "Row", "children" to arr(*kids), "justify" to "spaceAround", "align" to "center")
        domain(a, "41-sat-wide", "용산 일대예요. 가운데를 확대할게요.", "내 주변 · 8 km", listOf("img", "cap", "zin"),
            listOf(c("img", "Image", "url" to uri(wide), "fit" to "cover"), c("cap", "Text", "text" to "Sentinel-2 · 2025-10-28", "variant" to "caption")) + btn("zin", "확대", true))
        domain(a, "42-sat-zoom", "녹지가 27%, 한강 수면이 8%, 나머지는 시가지예요.", "확대 · 3 km", listOf("img", "r", "urb", "cap"),
            listOf(c("img", "Image", "url" to uri(zoom), "fit" to "cover"), row("r", "veg", "wat"),
                c("veg", "Gauge", "value" to 27, "unit" to "%", "label" to "녹지", "tone" to "green"), c("wat", "Gauge", "value" to 8, "unit" to "%", "label" to "수면", "tone" to "cyan"),
                c("urb", "Stat", "value" to "65", "unit" to "%", "label" to "시가지"), c("cap", "Text", "text" to "Sentinel-2 · 10 m", "variant" to "caption")))
    }
}
