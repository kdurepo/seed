package app.s.wear.memory;

import app.s.hub.Llm;
import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.core.JsonValue;
import com.openai.core.http.StreamResponse;
import com.openai.errors.OpenAIServiceException;
import com.openai.helpers.ChatCompletionAccumulator;
import com.openai.models.FunctionDefinition;
import com.openai.models.FunctionParameters;
import com.openai.models.chat.completions.ChatCompletion;
import com.openai.models.chat.completions.ChatCompletionAssistantMessageParam;
import com.openai.models.chat.completions.ChatCompletionChunk;
import com.openai.models.chat.completions.ChatCompletionCreateParams;
import com.openai.models.chat.completions.ChatCompletionFunctionTool;
import com.openai.models.chat.completions.ChatCompletionMessage;
import com.openai.models.chat.completions.ChatCompletionMessageFunctionToolCall;
import com.openai.models.chat.completions.ChatCompletionMessageToolCall;
import com.openai.models.chat.completions.ChatCompletionSystemMessageParam;
import com.openai.models.chat.completions.ChatCompletionToolMessageParam;
import com.openai.models.chat.completions.ChatCompletionUserMessageParam;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chat completions through the official OpenAI Java SDK (Apache-2.0): native tool calling, SSE streaming and
 * the SDK's ChatCompletionAccumulator, against any OpenAI-compatible endpoint (OpenAI, Gemini, OpenRouter,
 * Ollama, LM Studio, vLLM...). Messages and tools stay org.json in the rest of the app; this class converts.
 */
public final class SdkChat {
    private static volatile OpenAIClient client;
    private static volatile String clientKey = "";
    private static final ConcurrentHashMap<Thread, StreamResponse<ChatCompletionChunk>> OPEN = new ConcurrentHashMap<>();

    private SdkChat() {}

    static OpenAIClient client(Llm l) throws IOException {
        String id = l.base + "\n" + l.key;
        OpenAIClient c = client;
        if (c != null && id.equals(clientKey)) return c;
        synchronized (SdkChat.class) {
            if (client != null && id.equals(clientKey)) return client;
            if (client != null) try { client.close(); } catch (Exception ignored) {}
            client = OpenAIOkHttpClient.builder()
                    .baseUrl(Llm.validate(l.base))
                    .apiKey(l.key.isEmpty() ? "none" : l.key)
                    .timeout(Duration.ofSeconds(60))
                    .maxRetries(1)
                    .build();
            clientKey = id;
            return client;
        }
    }

    /** Stops the stream that thread t is reading. */
    public static void cancel(Thread t) {
        if (t == null) return;
        StreamResponse<ChatCompletionChunk> s = OPEN.remove(t);
        if (s != null) try { s.close(); } catch (Exception ignored) {}
        t.interrupt();
    }

    /** Streams one completion, calling d for each text piece, and returns {role, content, tool_calls?}. */
    public static JSONObject chat(Llm l, JSONArray messages, JSONArray tools, int maxTokens, Llm.Delta d) throws Exception {
        try {
            return run(l, messages, tools, maxTokens, d);
        } catch (OpenAIServiceException e) {
            // Servers without tool support reject the request: try once more without tools.
            if ((e.statusCode() == 400 || e.statusCode() == 422) && tools != null && tools.length() > 0) return run(l, messages, null, maxTokens, d);
            throw new IOException("HTTP " + e.statusCode() + " " + clip(String.valueOf(e.body()), 200));
        }
    }

    private static JSONObject run(Llm l, JSONArray messages, JSONArray tools, int maxTokens, Llm.Delta d) throws Exception {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        ChatCompletionCreateParams.Builder b = ChatCompletionCreateParams.builder().model(l.model);
        if (maxTokens > 0) b.maxTokens((long) maxTokens);
        for (int i = 0; i < messages.length(); i++) addMessage(b, messages.getJSONObject(i));
        if (tools != null) for (int i = 0; i < tools.length(); i++) b.addTool(tool(tools.getJSONObject(i)));
        ChatCompletionAccumulator acc = ChatCompletionAccumulator.create();
        Thread me = Thread.currentThread();
        try (StreamResponse<ChatCompletionChunk> s = client(l).chat().completions().createStreaming(b.build())) {
            OPEN.put(me, s);
            Iterator<ChatCompletionChunk> it = s.stream().iterator();
            while (it.hasNext()) {
                if (me.isInterrupted()) throw new InterruptedException();
                ChatCompletionChunk chunk = acc.accumulate(it.next());
                for (ChatCompletionChunk.Choice ch : chunk.choices()) {
                    String piece = ch.delta().content().orElse("");
                    if (!piece.isEmpty() && d != null) d.text(piece);
                }
            }
        } finally { OPEN.remove(me); }
        if (me.isInterrupted()) throw new InterruptedException();
        ChatCompletion cc = acc.chatCompletion();
        ChatCompletionMessage m = cc.choices().get(0).message();
        JSONObject out = new JSONObject().put("role", "assistant").put("content", m.content().orElse(""));
        List<ChatCompletionMessageToolCall> calls = m.toolCalls().orElse(null);
        if (calls != null && !calls.isEmpty()) {
            JSONArray a = new JSONArray();
            for (ChatCompletionMessageToolCall c : calls) {
                ChatCompletionMessageFunctionToolCall f = c.function().orElse(null);
                if (f == null) continue;
                a.put(new JSONObject().put("id", f.id()).put("type", "function")
                        .put("function", new JSONObject().put("name", f.function().name()).put("arguments", f.function().arguments())));
            }
            if (a.length() > 0) out.put("tool_calls", a);
        }
        return out;
    }

    private static void addMessage(ChatCompletionCreateParams.Builder b, JSONObject m) throws Exception {
        String role = m.optString("role");
        String content = m.isNull("content") ? "" : m.optString("content", "");
        switch (role) {
            case "system": b.addMessage(ChatCompletionSystemMessageParam.builder().content(content).build()); break;
            case "tool": b.addMessage(ChatCompletionToolMessageParam.builder().toolCallId(m.optString("tool_call_id")).content(content).build()); break;
            case "assistant": {
                ChatCompletionAssistantMessageParam.Builder a = ChatCompletionAssistantMessageParam.builder();
                if (!content.isEmpty()) a.content(content);
                JSONArray calls = m.optJSONArray("tool_calls");
                if (calls != null) for (int i = 0; i < calls.length(); i++) {
                    JSONObject c = calls.getJSONObject(i), fn = c.getJSONObject("function");
                    a.addToolCall(ChatCompletionMessageFunctionToolCall.builder().id(c.optString("id"))
                            .function(ChatCompletionMessageFunctionToolCall.Function.builder().name(fn.optString("name")).arguments(fn.optString("arguments", "{}")).build())
                            .build());
                }
                if (content.isEmpty() && (calls == null || calls.length() == 0)) a.content("");
                b.addMessage(a.build());
                break;
            }
            default: b.addMessage(ChatCompletionUserMessageParam.builder().content(content).build());
        }
    }

    private static ChatCompletionFunctionTool tool(JSONObject spec) throws Exception {
        JSONObject f = spec.optJSONObject("function") != null ? spec.getJSONObject("function") : spec;
        FunctionParameters.Builder p = FunctionParameters.builder();
        JSONObject params = f.optJSONObject("parameters");
        if (params == null) params = new JSONObject().put("type", "object").put("properties", new JSONObject());
        for (Iterator<String> it = params.keys(); it.hasNext(); ) { String k = it.next(); p.putAdditionalProperty(k, JsonValue.from(plain(params.get(k)))); }
        return ChatCompletionFunctionTool.builder().function(FunctionDefinition.builder()
                .name(f.getString("name")).description(f.optString("description", "")).parameters(p.build()).build()).build();
    }

    /** org.json to plain Maps and Lists for JsonValue.from. */
    static Object plain(Object v) throws Exception {
        if (v instanceof JSONObject) {
            JSONObject o = (JSONObject) v; Map<String, Object> m = new HashMap<>();
            for (Iterator<String> it = o.keys(); it.hasNext(); ) { String k = it.next(); m.put(k, plain(o.get(k))); }
            return m;
        }
        if (v instanceof JSONArray) {
            JSONArray a = (JSONArray) v; List<Object> l = new ArrayList<>();
            for (int i = 0; i < a.length(); i++) l.add(plain(a.get(i)));
            return l;
        }
        return v == JSONObject.NULL ? null : v;
    }

    private static String clip(String s, int n) { return s.length() <= n ? s : s.substring(0, n); }
}
