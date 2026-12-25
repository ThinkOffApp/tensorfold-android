package com.thinkoff.tensorfold

import org.json.JSONArray
import org.json.JSONObject

/**
 * MCP server config in the shape used by Claude, Cursor, Grok, and MCP Inspector:
 * stdio `{command, args}` or HTTP `{url}` (optional bearer token / Authorization header).
 * The app runs the built-in stdio servers in-process; other commands are rejected.
 */
object McpConfig {
    const val BUILTIN_COMMAND = "python"
    const val BUILTIN_SCRIPT = "local_mcp.py"
    const val BUILTIN_SPEC = "python local_mcp.py"
    const val NEWTERMUX_SCRIPT = "newtermux_mcp.py"
    const val NEWTERMUX_MODULE = "newtermux_mcp"
    const val NEWTERMUX_SPEC = "python newtermux_mcp.py"

    data class Entry(
        val command: String?,
        val args: List<String>,
        val url: String?,
        val token: String,
        val enableTool: String?,
        val name: String? = null,
    ) {
        fun isStdio(): Boolean = !command.isNullOrBlank()

        fun spec(): String = if (isStdio()) specOf(command!!, args) else url!!.trim()

        fun toJson(): JSONObject {
            val o = JSONObject()
            if (isStdio()) {
                o.put("command", command)
                val a = JSONArray()
                for (arg in args) a.put(arg)
                o.put("args", a)
            } else {
                o.put("url", url)
            }
            if (!name.isNullOrBlank()) o.put("name", name)
            if (!enableTool.isNullOrBlank()) o.put("enableTool", enableTool)
            return o
        }
    }

    @JvmStatic
    fun builtin(token: String = "", enableTool: String? = null): Entry =
        Entry(BUILTIN_COMMAND, listOf(BUILTIN_SCRIPT), null, token, enableTool)

    @JvmStatic
    fun newTermux(token: String = "", enableTool: String? = null): Entry =
        Entry(BUILTIN_COMMAND, listOf(NEWTERMUX_SCRIPT), null, token, enableTool)

    @JvmStatic
    fun isNewTermux(spec: String?): Boolean {
        if (spec.isNullOrBlank()) return false
        return try {
            inProcessModule(spec) == NEWTERMUX_MODULE
        } catch (_: Exception) {
            false
        }
    }

    /** Chaquopy module for a built-in stdio spec. */
    @JvmStatic
    fun inProcessModule(spec: String?): String {
        val e = parseSpec(spec ?: "", "")
        require(e.isStdio() && isBuiltinPython(e)) { "not an in-process MCP server" }
        val script = e.args.last().substringAfterLast('/')
        return if (script == NEWTERMUX_SCRIPT || script == NEWTERMUX_MODULE) NEWTERMUX_MODULE else "local_mcp"
    }

    @JvmStatic
    fun isInProcess(spec: String?): Boolean {
        if (spec.isNullOrBlank()) return false
        return try {
            val e = parseSpec(spec, "")
            e.isStdio() && isBuiltinPython(e)
        } catch (_: Exception) {
            false
        }
    }

    @JvmStatic
    fun parseSpec(raw: String, token: String): Entry {
        val s = raw.trim()
        if (s.startsWith("{")) return parseObject(JSONObject(s), token)
        if (s.startsWith("http://") || s.startsWith("https://")) {
            return Entry(null, emptyList(), s, token, null)
        }
        legacyInProcess(s, token)?.let { return it }
        val parts = splitCommand(s)
        require(parts.isNotEmpty()) { "empty MCP server" }
        return Entry(parts[0], parts.drop(1), null, token, null).also { requireRunnable(it) }
    }

    @JvmStatic
    fun parseObject(o: JSONObject, fallbackToken: String): Entry {
        val enable = o.optString("enableTool", "").ifBlank { null }
        val name = o.optString("name", "").ifBlank { null }?.let(::validatedName)
        val token = tokenFrom(o, fallbackToken)
        val command = o.optString("command", "").trim()
        val url = o.optString("url", "").trim()
        val type = o.optString("type", "").trim().lowercase()
        if (command.isNotEmpty() || type == "stdio") {
            require(command.isNotEmpty()) { "stdio MCP needs command" }
            val args = readArgs(o.opt("args"))
            return Entry(command, args, null, token, enable, name).also { requireRunnable(it) }
        }
        require(url.isNotEmpty()) { "MCP server needs command or url" }
        legacyInProcess(url, token, enable)?.let { return it.copy(name = name) }
        if (isInProcess(url)) {
            return (if (isNewTermux(url)) newTermux(token, enable) else builtin(token, enable)).copy(name = name)
        }
        require(url.startsWith("http://") || url.startsWith("https://")) {
            "HTTP MCP url must start with http:// or https://"
        }
            return Entry(null, emptyList(), url, token, enable, name)
    }

    /** Accepts mcpServers / servers maps, a single entry, or a legacy array of {url, token}. */
    @JvmStatic
    fun parseBootstrap(text: String): List<Entry> {
        val t = text.trim()
        if (t.startsWith("[")) {
            val arr = JSONArray(t)
            return buildList {
                for (i in 0 until arr.length()) {
                    add(parseObject(arr.getJSONObject(i), arr.getJSONObject(i).optString("token", "")))
                }
            }
        }
        val root = JSONObject(t)
        val map = root.optJSONObject("mcpServers") ?: root.optJSONObject("servers")
        if (map != null) {
            val enable = root.optString("enableTool", "").ifBlank { null }
            val seen = HashSet<String>()
            return buildList {
                val keys = map.keys()
                while (keys.hasNext()) {
                    val name = keys.next()
                    val canonical = validatedName(name)
                    require(seen.add(canonical)) { "MCP names must be unique, ignoring case." }
                    val e = parseObject(map.getJSONObject(name), "")
                    add(e.copy(name = canonical, enableTool = e.enableTool ?: enable))
                }
            }
        }
        return listOf(parseObject(root, root.optString("token", "")))
    }

    @JvmStatic
    fun validatedName(value: String): String {
        val name = value.trim().lowercase()
        require(name.matches(Regex("[a-z0-9]{1,32}"))) { "MCP name must use 1–32 letters or digits." }
        return name
    }

    @JvmStatic
    fun display(spec: String?): String {
        if (spec.isNullOrBlank()) return ""
        return try {
            parseSpec(spec, "").spec()
        } catch (_: Exception) {
            spec
        }
    }

    private fun requireRunnable(e: Entry) {
        if (!e.isStdio()) return
        require(isBuiltinPython(e)) {
            "This app runs built-in stdio servers as command python, args local_mcp.py or newtermux_mcp.py. Other commands stay on the host."
        }
    }

    private fun isBuiltinPython(e: Entry): Boolean {
        if (!e.isStdio()) return false
        val cmd = e.command!!.substringAfterLast('/').lowercase()
        if (cmd != "python" && cmd != "python3" && !cmd.matches(Regex("python3\\.\\d+"))) return false
        val args = e.args
        if (args.size == 1 && isBuiltinScript(args[0])) return true
        if (args.size == 2 && args[0] == "-m" && (args[1] == "local_mcp" || args[1] == NEWTERMUX_MODULE)) return true
        return false
    }

    private fun isBuiltinScript(arg: String): Boolean {
        val script = arg.substringAfterLast('/')
        return script == BUILTIN_SCRIPT || script == NEWTERMUX_SCRIPT
    }

    private fun legacyInProcess(raw: String, token: String, enableTool: String? = null): Entry? {
        val name = legacyName(raw) ?: return null
        return if (name == "newtermux") newTermux(token, enableTool) else builtin(token, enableTool)
    }

    private fun legacyName(s: String): String? {
        val u = s.trim()
        val name = when {
            u == "/python" || u == "file:///python" || u == "local://python" -> "python"
            u == "/newtermux" || u == "file:///newtermux" || u == "local://newtermux" -> "newtermux"
            u.startsWith("local://") -> u.substring(7).trim('/')
            else -> return null
        }
        return if (name == "python" || name == "newtermux") name else null
    }

    private fun specOf(command: String, args: List<String>): String =
        (listOf(command) + args).joinToString(" ")

    private fun splitCommand(s: String): List<String> =
        s.split(Regex("\\s+")).filter { it.isNotEmpty() }

    private fun readArgs(raw: Any?): List<String> {
        when (raw) {
            null, JSONObject.NULL -> return emptyList()
            is JSONArray -> return buildList {
                for (i in 0 until raw.length()) add(raw.getString(i))
            }
            is String -> return if (raw.isBlank()) emptyList() else splitCommand(raw)
            else -> throw IllegalArgumentException("args must be an array")
        }
    }

    private fun tokenFrom(o: JSONObject, fallback: String): String {
        val direct = o.optString("token", "").trim()
        if (direct.isNotEmpty()) return direct
        val headers = o.optJSONObject("headers") ?: return fallback
        val auth = headers.optString("Authorization", headers.optString("authorization", "")).trim()
        if (auth.startsWith("Bearer ", ignoreCase = true)) return auth.substring(7).trim()
        return fallback
    }
}
