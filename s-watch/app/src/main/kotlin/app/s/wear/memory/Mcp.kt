package app.s.wear.memory

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.sse.SSE
import io.ktor.client.request.header
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.ClientOptions
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequest
import io.modelcontextprotocol.kotlin.sdk.types.CallToolRequestParams
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import io.modelcontextprotocol.kotlin.sdk.types.Tool
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/**
 * MCP client hub (official MCP Kotlin SDK, Streamable HTTP transport).
 * The user adds any MCP server (name, URL, optional bearer token) in the menu; its tools are
 * listed with tools/list and offered to the model as functions named mcp_<server>_<tool>.
 * Nothing about any server is built in.
 */
class Mcp(private val file: File, private val clientName: String, private val clientVersion: String) {
    class Server(val name: String, val url: String, val token: String)
    private class Entry(val server: String, val tool: String)

    private val servers = ArrayList<Server>()
    private val clients = ConcurrentHashMap<String, Client>()
    private val tools = ConcurrentHashMap<String, List<Tool>>()
    private val errors = ConcurrentHashMap<String, String>()
    private val index = ConcurrentHashMap<String, Entry>()

    /** Bumped whenever the set of offered tools changes. */
    @Volatile var version = 0; private set

    private val http by lazy {
        HttpClient(OkHttp) {
            install(SSE)
            install(HttpTimeout) { requestTimeoutMillis = TIMEOUT_MS; connectTimeoutMillis = 10_000 }
        }
    }

    init { load() }

    @Synchronized private fun load() {
        servers.clear()
        if (!file.exists()) return
        try {
            val a = JSONArray(file.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { servers.add(Server(it.getString("name"), it.getString("url"), it.optString("token"))) }
        } catch (_: Exception) {}
    }

    @Synchronized private fun save() {
        val a = JSONArray()
        for (s in servers) a.put(JSONObject().put("name", s.name).put("url", s.url).put("token", s.token))
        file.parentFile?.mkdirs()
        file.writeText(a.toString())
    }

    /** Servers with their state, for the menu panel (tokens are never returned). */
    @Synchronized fun list(): JSONArray {
        val a = JSONArray()
        for (s in servers) a.put(JSONObject().put("name", s.name).put("url", s.url).put("hasToken", s.token.isNotEmpty())
            .put("tools", tools[s.name]?.size ?: -1).put("error", errors[s.name] ?: ""))
        return a
    }

    /** Adds or replaces a server and connects to it. Returns its tool count, or throws with the reason. */
    fun add(name: String, url: String, token: String): Int {
        val n = slug(name)
        require(n.isNotEmpty()) { "name" }
        val u = url.trim()
        require(u.startsWith("https://") || u.startsWith("http://")) { "url" }
        synchronized(this) {
            val old = servers.indexOfFirst { it.name == n }
            val keep = if (token.isBlank() && old >= 0) servers[old].token else token.trim()
            val s = Server(n, u, keep)
            if (old >= 0) servers[old] = s else servers.add(s)
            save()
        }
        disconnect(n)
        return refresh(n)
    }

    fun remove(name: String) {
        synchronized(this) { servers.removeAll { it.name == name }; save() }
        disconnect(name)
        tools.remove(name); errors.remove(name); reindex()
    }

    /** Connects (if needed) and lists the server's tools. */
    fun refresh(name: String): Int {
        val s = synchronized(this) { servers.firstOrNull { it.name == name } } ?: return 0
        return try {
            val list = runBlocking {
                withTimeout(TIMEOUT_MS) {
                    val c = client(s)
                    val all = ArrayList<Tool>()
                    var cursor: String? = null
                    do {
                        val r = c.listTools(io.modelcontextprotocol.kotlin.sdk.types.ListToolsRequest(cursor))
                        all.addAll(r.tools); cursor = r.nextCursor
                    } while (!cursor.isNullOrEmpty() && all.size < MAX_TOOLS)
                    all
                }
            }
            tools[name] = list; errors.remove(name); reindex(); list.size
        } catch (e: Throwable) {
            disconnect(name); tools.remove(name); errors[name] = e.message ?: e.toString(); reindex()
            throw IllegalStateException(errors[name], e)
        }
    }

    /** Connects every saved server once (errors are kept per server). */
    fun refreshAll() { for (s in synchronized(this) { servers.toList() }) if (tools[s.name] == null) try { refresh(s.name) } catch (_: Exception) {} }

    private suspend fun client(s: Server): Client {
        clients[s.name]?.let { return it }
        val transport = StreamableHttpClientTransport(http, s.url) {
            if (s.token.isNotEmpty()) header("Authorization", "Bearer " + s.token)
        }
        val c = Client(Implementation(clientName, clientVersion), ClientOptions())
        c.connect(transport)
        clients[s.name] = c
        return c
    }

    private fun disconnect(name: String) {
        clients.remove(name)?.let { c -> try { runBlocking { withTimeout(3_000) { c.close() } } } catch (_: Throwable) {} }
    }

    private fun reindex() {
        index.clear()
        for ((srv, list) in tools) for (t in list) index[fnName(srv, t.name)] = Entry(srv, t.name)
        version++
    }

    fun owns(fn: String) = index.containsKey(fn)

    /** OpenAI-style function specs for every listed MCP tool. */
    fun specs(): JSONArray {
        val a = JSONArray()
        for ((srv, list) in tools) for (t in list) {
            val p = JSONObject().put("type", "object")
            t.inputSchema.properties?.let { p.put("properties", JSONObject(it.toString())) } ?: p.put("properties", JSONObject())
            t.inputSchema.required?.let { if (it.isNotEmpty()) p.put("required", JSONArray(it)) }
            val d = listOfNotNull(t.title, t.description).joinToString(": ").ifEmpty { t.name }
            a.put(JSONObject().put("type", "function").put("function", JSONObject()
                .put("name", fnName(srv, t.name)).put("description", "[MCP $srv] " + d.take(MAX_DESC)).put("parameters", p)))
        }
        return a
    }

    /** Runs an MCP tool; returns {text, structured?, isError?}. */
    fun call(fn: String, args: JSONObject): JSONObject {
        val e = index[fn] ?: return JSONObject().put("error", "unknown MCP tool")
        val s = synchronized(this) { servers.firstOrNull { it.name == e.server } } ?: return JSONObject().put("error", "server removed")
        val r = runBlocking {
            withTimeout(TIMEOUT_MS) {
                client(s).callTool(CallToolRequest(CallToolRequestParams(e.tool, Json.parseToJsonElement(args.toString()).jsonObject)))
            }
        }
        val text = StringBuilder()
        for (b in r.content) if (b is TextContent) { if (text.isNotEmpty()) text.append('\n'); text.append(b.text) }
        val o = JSONObject().put("server", e.server).put("tool", e.tool).put("text", text.toString().take(MAX_TEXT))
        r.structuredContent?.let { o.put("structured", JSONObject(it.toString())) }
        if (r.isError == true) o.put("isError", true)
        return o
    }

    companion object {
        const val TIMEOUT_MS = 30_000L
        const val MAX_TOOLS = 64
        const val MAX_DESC = 300
        const val MAX_TEXT = 8_000
        fun slug(s: String) = s.trim().lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').take(16)
        fun fnName(server: String, tool: String) = ("mcp_" + server + "_" + tool.replace(Regex("[^A-Za-z0-9_-]"), "_")).take(64)
    }
}
