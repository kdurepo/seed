package app.s.hub;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.*;

public class HubCoreTest {
    @Test public void gatewayRoundTripAndRejectsWrongCode() throws Exception {
        Gateway a = new Gateway("ABCD-EFGH-JKMN"), b = new Gateway("abcd efgh jkmn"), wrong = new Gateway("ABCD-EFGH-JKMP");
        String sealed = a.seal("{\"path\":\"/s/hub/hello\"}");
        assertEquals("{\"path\":\"/s/hub/hello\"}", b.open(sealed));
        try { wrong.open(sealed); fail("wrong code must not decrypt"); } catch (Exception expected) {}
    }

    /** Frame sealed by the Go PC node (s-pc/node_test.go) so both sides stay compatible. */
    @Test public void gatewayOpensFrameFromFixedNonce() throws Exception {
        Gateway g = new Gateway("TEST-CODE-0001");
        assertEquals("from-go", g.open("zQKHCBAUZUeJRC3tB4iT4YI5p3KuHcJeqB/q4oY8IhFkWqI="));
        String plain = "hello";
        assertEquals(plain, g.open(g.seal(plain)));
        assertTrue(Gateway.newCode().matches("[A-Z2-9]{4}-[A-Z2-9]{4}-[A-Z2-9]{4}"));
    }

    @Test public void agentLoopRunsToolsThenAnswers() throws Exception {
        final int[] calls = {0};
        Agent.Model model = (messages, tools) -> {
            calls[0]++;
            if (calls[0] == 1) return new JSONObject().put("role", "assistant").put("content", "확인할게요")
                    .put("tool_calls", new JSONArray().put(new JSONObject().put("id", "c1").put("type", "function")
                            .put("function", new JSONObject().put("name", "battery").put("arguments", "{}"))));
            JSONObject last = messages.getJSONObject(messages.length() - 1);
            assertEquals("tool", last.getString("role"));
            assertTrue(last.getString("content").contains("77"));
            return new JSONObject().put("role", "assistant").put("content", "배터리는 77%예요");
        };
        StringBuilder log = new StringBuilder();
        String out = Agent.run(model, "sys", null, "배터리?", new Agent.Tools() {
            public JSONArray specs() throws Exception { return new JSONArray().put(Hub.fn("battery", "b", new JSONObject())); }
            public JSONObject run(String n, JSONObject a) throws Exception { return new JSONObject().put("battery", 77); }
        }, (k, t) -> log.append(k).append(':').append(t).append('\n'), 6);
        assertEquals("배터리는 77%예요", out);
        assertTrue(log.toString().contains("tool:battery"));
    }

    @Test public void slugAndEncodeLimits() throws Exception {
        assertEquals("my_pc_node", Hub.slug("My PC node!"));
        StringBuilder big = new StringBuilder();
        for (int i = 0; i < 200000; i++) big.append('x');
        byte[] b = Hub.encode(new JSONObject().put("text", big.toString()));
        assertTrue(b.length < Hub.MAX_BYTES);
    }
}
