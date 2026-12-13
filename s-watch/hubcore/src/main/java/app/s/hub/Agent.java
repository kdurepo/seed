package app.s.hub;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Tool-calling loop shared by the watch master and the phone node (the PC node has the same loop in Go).
 * It plans, calls tools, reads results and repeats until the model answers in plain text or the round budget ends.
 */
public final class Agent {
    /** Answer when the round budget runs out; apps set it from their string resources. */
    public static volatile String limitText = "Step limit reached.";

    public interface Tools {
        JSONArray specs() throws Exception;
        JSONObject run(String name, JSONObject args) throws Exception;
    }
    public interface Progress { void step(String kind, String text); }
    public interface Model { JSONObject chat(JSONArray messages, JSONArray tools) throws Exception; }

    public static String run(Model llm, String system, JSONArray history, String task, Tools tools, Progress p, int maxRounds) throws Exception {
        JSONArray messages = new JSONArray().put(new JSONObject().put("role", "system").put("content", system));
        if (history != null) for (int i = 0; i < history.length(); i++) messages.put(history.get(i));
        messages.put(new JSONObject().put("role", "user").put("content", task));
        JSONArray specs = tools == null ? null : tools.specs();
        for (int round = 0; round < maxRounds; round++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            JSONObject reply = llm.chat(messages, round == maxRounds - 1 ? null : specs);
            JSONArray calls = reply.optJSONArray("tool_calls");
            String text = reply.optString("content", "");
            if (text.equals("null")) text = "";
            if (calls == null || calls.length() == 0) return text;
            if (!text.trim().isEmpty() && p != null) p.step("step", text.trim());
            messages.put(reply);
            for (int i = 0; i < Math.min(calls.length(), 8); i++) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                JSONObject call = calls.getJSONObject(i), fn = call.getJSONObject("function");
                String name = fn.getString("name");
                JSONObject args;
                try { args = new JSONObject(fn.optString("arguments", "{}").isEmpty() ? "{}" : fn.optString("arguments", "{}")); }
                catch (Exception e) { args = new JSONObject(); }
                if (p != null) p.step("tool", name + " " + Hub.clip(args.toString(), 160));
                JSONObject result;
                try { result = tools.run(name, args); }
                catch (InterruptedException e) { throw e; }
                catch (Exception e) { result = new JSONObject().put("error", String.valueOf(e.getMessage())); }
                messages.put(new JSONObject().put("role", "tool").put("tool_call_id", call.optString("id", name + i)).put("content", Hub.clip(result.toString(), 12000)));
            }
        }
        return limitText;
    }
}
