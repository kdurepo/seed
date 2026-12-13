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
        a.plan.add(MemoryActivity.PlanRow("map_analyze", a.getString(R.string.tool_map_analyze).removeSuffix(a.getString(R.string.plan_busy_suffix)), "녹지와 건물", true))
        a.plan.add(MemoryActivity.PlanRow("math_eval", a.getString(R.string.tool_math_eval).removeSuffix(a.getString(R.string.plan_busy_suffix)), "web-mercator-ground-resolution", false))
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
}
