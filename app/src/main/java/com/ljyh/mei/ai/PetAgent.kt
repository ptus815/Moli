package com.ljyh.mei.ai

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/** OpenAI-compatible chat agent with local tools + optional HTTP MCP tools. */
class PetAgent(
    private val baseUrl: String,
    private val apiKey: String,
    private val model: String,
    private val mcpUrl: String,
    private val localTools: Map<String, suspend (JsonObject) -> String>,
) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(120, TimeUnit.SECONDS).build()
    private val json = "application/json".toMediaType()

    private fun toolSchemas(): JsonArray {
        val tools = JsonArray()
        fun add(name: String, desc: String, props: JsonObject, required: List<String>) {
            val params = JsonObject().apply {
                addProperty("type", "object"); add("properties", props)
                add("required", JsonArray().apply { required.forEach(::add) })
            }
            tools.add(JsonObject().apply {
                addProperty("type", "function")
                add("function", JsonObject().apply {
                    addProperty("name", name); addProperty("description", desc); add("parameters", params)
                })
            })
        }
        fun strProp(desc: String) = JsonObject().apply { addProperty("type", "string"); addProperty("description", desc) }
        add("set_pet_image", "Download an image URL and set it as the pet sprite sheet",
            JsonObject().apply { add("url", strProp("image URL")); add("columns", JsonObject().apply { addProperty("type", "integer") }); add("rows", JsonObject().apply { addProperty("type", "integer") }) },
            listOf("url"))
        add("set_pet_enabled", "Enable or disable the interactive pet",
            JsonObject().apply { add("enabled", JsonObject().apply { addProperty("type", "boolean") }) }, listOf("enabled"))
        add("set_progress_style", "Set progress bar style: LINEAR, NEON_GLOW, SPECTRUM, STARLIGHT, MINIMAL",
            JsonObject().apply { add("style", strProp("style name")) }, listOf("style"))
        return tools
    }

    private suspend fun post(url: String, body: JsonObject, auth: Boolean): JsonObject = withContext(Dispatchers.IO) {
        val builder = Request.Builder().url(url).post(body.toString().toRequestBody(json))
        if (auth && apiKey.isNotBlank()) builder.header("Authorization", "Bearer $apiKey")
        client.newCall(builder.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            if (!response.isSuccessful) error("HTTP ${response.code}: ${text.take(300)}")
            JsonParser.parseString(text).asJsonObject
        }
    }

    private var mcpTools: JsonArray? = null
    private suspend fun loadMcpTools(): JsonArray {
        mcpTools?.let { return it }
        if (mcpUrl.isBlank()) return JsonArray().also { mcpTools = it }
        val resp = post(mcpUrl, JsonObject().apply {
            addProperty("jsonrpc", "2.0"); addProperty("id", 1); addProperty("method", "tools/list")
            add("params", JsonObject())
        }, auth = false)
        val list = resp.getAsJsonObject("result")?.getAsJsonArray("tools") ?: JsonArray()
        val converted = JsonArray()
        list.forEach { el ->
            val tool = el.asJsonObject
            converted.add(JsonObject().apply {
                addProperty("type", "function")
                add("function", JsonObject().apply {
                    addProperty("name", "mcp_" + tool.get("name").asString)
                    addProperty("description", tool.get("description")?.asString ?: "")
                    add("parameters", tool.get("inputSchema") ?: JsonObject().apply { addProperty("type", "object") })
                })
            })
        }
        return converted.also { mcpTools = it }
    }

    private suspend fun callMcp(name: String, args: JsonObject): String {
        val resp = post(mcpUrl, JsonObject().apply {
            addProperty("jsonrpc", "2.0"); addProperty("id", 2); addProperty("method", "tools/call")
            add("params", JsonObject().apply { addProperty("name", name); add("arguments", args) })
        }, auth = false)
        return resp.get("result")?.toString() ?: resp.get("error")?.toString() ?: "ok"
    }

    /** One user turn; loops on tool calls (max 6 rounds). Returns assistant text. */
    suspend fun chat(history: List<Pair<String, String>>): String {
        val messages = JsonArray()
        messages.add(JsonObject().apply {
            addProperty("role", "system")
            addProperty("content", "You are the AI pet assistant inside the Moli music app. " +
                "You can customize the interactive pet and progress bar with tools. Reply in the user's language.")
        })
        history.forEach { (role, content) ->
            messages.add(JsonObject().apply { addProperty("role", role); addProperty("content", content) })
        }
        val tools = toolSchemas().apply { loadMcpTools().forEach(::add) }
        repeat(6) {
            val resp = post(baseUrl.trimEnd('/') + "/chat/completions", JsonObject().apply {
                addProperty("model", model); add("messages", messages); add("tools", tools)
            }, auth = true)
            val message = resp.getAsJsonArray("choices")?.firstOrNull()?.asJsonObject
                ?.getAsJsonObject("message") ?: error("empty response")
            val calls = message.getAsJsonArray("tool_calls")
            if (calls == null || calls.isEmpty) {
                return message.get("content")?.takeIf { !it.isJsonNull }?.asString ?: ""
            }
            messages.add(message)
            calls.forEach { el ->
                val call = el.asJsonObject
                val fn = call.getAsJsonObject("function")
                val name = fn.get("name").asString
                val args = runCatching { JsonParser.parseString(fn.get("arguments").asString).asJsonObject }
                    .getOrDefault(JsonObject())
                val result = runCatching {
                    if (name.startsWith("mcp_")) callMcp(name.removePrefix("mcp_"), args)
                    else localTools[name]?.invoke(args) ?: "unknown tool $name"
                }.getOrElse { "error: ${it.message}" }
                messages.add(JsonObject().apply {
                    addProperty("role", "tool")
                    addProperty("tool_call_id", call.get("id").asString)
                    addProperty("content", result)
                })
            }
        }
        return "工具调用轮次过多，已停止。"
    }
}
