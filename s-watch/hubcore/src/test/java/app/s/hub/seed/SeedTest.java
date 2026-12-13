package app.s.hub.seed;

import static org.junit.Assert.*;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

/** The seed_mcp test suite (test/core.test.js, test/chart.test.js) ported; account/billing/HTTP tests do not apply on device. */
public class SeedTest {
    static Seed seed() throws Exception { return new Seed(Ledger.memory(Crypt.secret(), "a"), null); }
    static JSONObject j(String s) throws Exception { return new JSONObject(s); }

    @Test public void hashMatchesNodeJs() throws Exception {
        // node -e "import('./src/hash.js').then(h=>console.log(h.hash({b:2,a:1,s:'é\n',x:[1.5,true,null,1e-7,12345678.9]})))"
        assertEquals(Js.hash(j("{\"b\":2,\"a\":1}")), Js.hash(j("{\"a\":1,\"b\":2}")));
        assertEquals("27077903d03716c16e4b9c14b97ad137b0020a5752e6d7c3d90db0de403280d8", Js.hash(j("{\"b\":2,\"a\":1,\"s\":\"é\\n\"}")));
        assertEquals("{\"a\":1,\"b\":[1.5,true,null,1e-7,12345678.9,100]}", Js.canonical(j("{\"b\":[1.5,true,null,1e-7,12345678.9,100.0],\"a\":1}")));
        assertEquals("1e+21", Js.num(1e21));
        assertEquals("0.000001", Js.num(1e-6));
    }

    @Test public void hashAndIsolatedMemoryWithBackup() throws Exception {
        String master = Crypt.secret();
        Ledger s = Ledger.memory(master, "a"), other = Ledger.memory(master, "b");
        JSONObject n = s.append("memory", j("{\"text\":\"hello\"}"), new JSONArray());
        s.append("memory", j("{\"text\":\"world\"}"), new JSONArray().put(n.getString("id")));
        assertNull(other.get(n.getString("id")));
        try { other.append("memory", new JSONObject(), new JSONArray().put(n.getString("id"))); fail(); } catch (IllegalArgumentException expected) {}
        assertEquals(1, s.recall("hello", 10, "memory").size());
        assertEquals(2, s.verify().getInt("count"));
        JSONObject p = s.backup();
        assertEquals(2, Ledger.inspectBackup("a", p.getString("seed"), p.getJSONObject("backup")).getInt("count"));
        Ledger dest = Ledger.memory(Crypt.secret(), "a");
        assertEquals(2, dest.restore(p.getString("seed"), p.getJSONObject("backup")).getInt("restored"));
        assertTrue(dest.verify().getBoolean("valid"));
        java.util.List<JSONObject> nodes = dest.recall("", 10, "memory");
        assertEquals(nodes.get(1).getString("id"), nodes.get(0).getJSONArray("links").getString(0));
        try { dest.restore(p.getString("seed"), p.getJSONObject("backup")); fail(); } catch (IllegalStateException expected) {}
        try { Ledger.inspectBackup("b", p.getString("seed"), p.getJSONObject("backup")); fail(); } catch (Exception expected) {}
    }

    @Test public void persistsAndDetectsTampering() throws Exception {
        File f = Files.createTempFile("seed", ".jsonl").toFile(); f.delete();
        String master = Crypt.secret();
        Ledger a = new Ledger(f, master, "watch");
        a.append("memory", j("{\"text\":\"내일 7시 회의\"}"), new JSONArray());
        Ledger b = new Ledger(f, master, "watch");
        assertEquals(1, b.recall("회의", 5, "memory").size());
        assertTrue(b.verify().getBoolean("valid"));
        String text = new String(Files.readAllBytes(f.toPath()), "UTF-8").replace("\"seq\":1", "\"seq\":2");
        Files.write(f.toPath(), text.getBytes("UTF-8"));
        assertFalse(new Ledger(f, master, "watch").verify().getBoolean("valid"));
        try { new Ledger(f, Crypt.secret(), "watch").recall("", 5, "memory"); fail("wrong key must not open"); } catch (Exception expected) {}
    }

    @Test public void actualSatAndDependentTasks() throws Exception {
        Seed s = seed();
        JSONObject problem = j("{\"n\":2,\"clauses\":[[1,2],[-1,2],[1,-2]]}");
        JSONObject r = s.call("run", new JSONObject().put("goal", "solve").put("tasks", new JSONArray()
                .put(new JSONObject().put("id", "solve").put("op", "compute").put("deps", new JSONArray()).put("input", new JSONObject().put("kind", "cnf").put("problem", problem)))
                .put(new JSONObject().put("id", "verify").put("op", "verify").put("deps", new JSONArray().put("solve")).put("input", new JSONObject().put("kind", "cnf").put("problem", problem).put("assignment", j("{\"$ref\":\"solve.result.assignment\"}"))))));
        assertEquals("sat", r.getJSONObject("results").getJSONObject("solve").getJSONObject("value").getString("status"));
        assertTrue(r.getJSONObject("results").getJSONObject("verify").getJSONObject("value").getBoolean("valid"));
        try { s.call("run", j("{\"goal\":\"cycle\",\"tasks\":[{\"id\":\"a\",\"op\":\"render\",\"deps\":[\"a\"],\"input\":{\"title\":\"x\",\"data\":1}}]}")); fail(); } catch (IllegalArgumentException expected) {}
        JSONObject unsat = s.call("seed_compute", j("{\"kind\":\"cnf\",\"problem\":{\"n\":1,\"clauses\":[[1],[-1]]}}"));
        assertEquals("unsat", unsat.getString("status"));
        JSONObject rr = s.call("compute", j("{\"kind\":\"cnf\",\"problem\":{\"n\":3,\"engine\":\"rr\",\"clauses\":[[1,2,-3],[-1,3],[2,3]]}}"));
        assertEquals("sat", rr.getString("status"));
        assertEquals("RR + Core SAT cross-check", rr.getString("engine"));
    }

    @Test public void userDefinedSkillRegistrationAndExecution() throws Exception {
        Seed s = seed();
        JSONObject k = s.call("skill_register", j("{\"name\":\"custom\",\"specification\":\"Process the supplied data and return its digest.\",\"inputs\":[\"value\"],\"tasks\":[{\"id\":\"first\",\"op\":\"data\",\"deps\":[],\"input\":{\"value\":{\"$input\":\"value\"}}},{\"id\":\"second\",\"op\":\"hash\",\"deps\":[\"first\"],\"input\":{\"value\":{\"$ref\":\"first.value\"}}}]}"));
        JSONObject r = s.call("skill_run", new JSONObject().put("id", k.getString("id")).put("inputs", j("{\"value\":{\"x\":42}}")).put("remember", true));
        assertEquals(Js.hash(j("{\"x\":42}")), r.getJSONObject("results").getJSONObject("second").getJSONObject("value").getString("digest"));
        assertTrue(r.has("node"));
        assertEquals(1, s.call("skill_list", new JSONObject()).getJSONArray("skills").length());
        try { s.call("skill_run", new JSONObject().put("id", k.getString("id")).put("inputs", new JSONObject())); fail(); } catch (IllegalArgumentException expected) {}
        JSONObject k2 = s.call("skill_register", j("{\"name\":\"custom\",\"specification\":\"New version\",\"inputs\":[]}"));
        assertEquals(k.getString("id"), k2.getJSONArray("links").getString(0));
        // without tasks and without a model the host has to plan
        assertEquals("needs_host_plan", s.call("run", j("{\"goal\":\"anything\"}")).getString("status"));
        assertEquals("needs_host_plan", s.call("skill_run", new JSONObject().put("id", k2.getString("id")).put("inputs", new JSONObject())).getString("status"));
    }

    @Test public void modelPlansAndAgentAnalyses() throws Exception {
        Seed s = new Seed(Ledger.memory(Crypt.secret(), "a"), (system, user) -> system.startsWith("Build")
                ? "```json\n{\"tasks\":[{\"id\":\"d\",\"op\":\"data\",\"deps\":[],\"input\":{\"value\":[3,4]}},{\"id\":\"c\",\"op\":\"chart\",\"deps\":[\"d\"],\"input\":{\"type\":\"line\",\"labels\":[\"a\",\"b\"],\"values\":{\"$ref\":\"d.value\"}}},{\"id\":\"x\",\"op\":\"agent\",\"deps\":[],\"input\":{\"role\":\"coach\",\"goal\":\"explain\"}}]}\n```"
                : "analysis text");
        JSONObject r = s.call("seed_run", j("{\"goal\":\"chart my numbers\"}"));
        assertEquals("done", r.getString("status"));
        assertTrue(r.getJSONObject("results").getJSONObject("c").getJSONObject("value").getString("svg").contains("polyline"));
        assertEquals("analysis text", r.getJSONObject("results").getJSONObject("x").getJSONObject("value").getString("answer"));
        assertTrue(s.call("status", new JSONObject()).getBoolean("serverModel"));
    }

    @Test public void charts() throws Exception {
        JSONObject r = Chart.chart(j("{\"type\":\"bar\",\"title\":\"월별 매출\",\"labels\":[\"1월\",\"2월\"],\"values\":[10,20]}"));
        assertEquals("bar", r.getString("chartType"));
        assertTrue(r.getString("svg").startsWith("<svg") && r.getString("svg").contains("월별 매출"));
        assertEquals("bar", r.getJSONObject("vegaLite").getString("mark"));
        assertTrue(r.getString("markdownTable").contains("1월 | 10"));
        assertTrue(Chart.chart(j("{\"type\":\"line\",\"labels\":[\"a\",\"b\"],\"series\":[{\"name\":\"x\",\"values\":[1,3]},{\"name\":\"y\",\"values\":[2,2]}]}")).getString("svg").contains("polyline"));
        assertTrue(Chart.chart(j("{\"type\":\"pie\",\"data\":[[\"사과\",30],[\"배\",70]]}")).getString("svg").contains("70%"));
        assertEquals("scatter", Chart.chart(j("{\"type\":\"scatter\",\"values\":[1,2,3]}")).getString("chartType"));
        try { Chart.chart(j("{\"type\":\"pie\",\"values\":[1,-1]}")); fail(); } catch (IllegalArgumentException e) { assertTrue(e.getMessage().contains("non-negative")); }
        try { Chart.chart(j("{\"values\":[]}")); fail(); } catch (IllegalArgumentException e) { assertTrue(e.getMessage().contains("required")); }
        try { Chart.chart(j("{\"values\":[\"x\"]}")); fail(); } catch (IllegalArgumentException e) { assertTrue(e.getMessage().contains("finite")); }
        Chart.Spec spec = Chart.parseRequest("월별 매출 1월 10, 2월 25, 3월 15 막대 차트 그려줘");
        assertEquals("bar", spec.type);
        assertEquals(java.util.Arrays.asList(10.0, 25.0, 15.0), spec.series.get(0).values);
        assertEquals("pie", Chart.chart(j("{\"request\":\"점유율 사과 30 배 70 파이 차트\"}")).getString("chartType"));
        JSONObject hostile = Chart.chart(j("{\"title\":\"<script>alert(1)</script>\",\"labels\":[\"<b>x</b>\"],\"values\":[1]}"));
        assertFalse(hostile.getString("svg").contains("<script>"));
        assertTrue(hostile.getString("svg").contains("&lt;script&gt;"));
    }

    @Test public void svgMatchesNodeOutput() throws Exception {
        // reference strings produced by the Node.js chart.js for the same inputs
        String bar = Chart.chart(j("{\"type\":\"bar\",\"title\":\"t\",\"labels\":[\"a\",\"b\",\"c\"],\"values\":[1,2.5,-3]}")).getString("svg");
        String pie = Chart.chart(j("{\"type\":\"pie\",\"data\":[[\"x\",1],[\"y\",2]]}")).getString("svg");
        assertEquals(res("/seed/ref_bar.svg"), bar);
        assertEquals(res("/seed/ref_pie.svg"), pie);
    }

    static String res(String name) throws Exception { try (java.io.InputStream in = SeedTest.class.getResourceAsStream(name)) { return new String(in.readAllBytes(), "UTF-8"); } }

    @Test public void toolsAndSpecs() throws Exception {
        assertEquals(12, Seed.tools().length());
        JSONArray f = Seed.functionSpecs();
        assertEquals("seed_skill_register", f.getJSONObject(0).getJSONObject("function").getString("name"));
        assertTrue(Seed.handles("seed_remember"));
        assertFalse(Seed.handles("remember"));
        Seed s = seed();
        JSONObject m = s.call("seed_remember", j("{\"value\":{\"text\":\"우유 사기\"}}"));
        assertEquals(1, s.call("seed_recall", j("{\"query\":\"우유\"}")).getJSONArray("nodes").length());
        assertEquals("memory", s.call("seed_node", new JSONObject().put("id", m.getString("id"))).getJSONObject("node").getString("kind"));
        assertTrue(s.call("seed_node", new JSONObject()).getBoolean("valid"));
        assertTrue(s.call("seed_verify", new JSONObject().put("kind", "hash").put("payload", 5).put("expected", Js.hash(5))).getBoolean("valid"));
        assertEquals("view", s.call("seed_render", j("{\"title\":\"x\",\"data\":[1]}")).getString("type"));
    }
}
