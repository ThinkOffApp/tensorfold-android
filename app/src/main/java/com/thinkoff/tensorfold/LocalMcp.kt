package com.thinkoff.tensorfold

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONArray
import org.json.JSONObject

/** In-process MCP through a built-in Chaquopy module (same contract as [Remote]). */
class LocalMcp(override val url: String, private val ctx: Context) : McpLink {
    private val moduleName = McpConfig.inProcessModule(url)

    init {
        require(McpConfig.isInProcess(url)) { "bad in-process MCP command: $url" }
    }

    private val module: PyObject by lazy {
        synchronized(PY_LOCK) {
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(ctx.applicationContext))
            }
            NewTermuxBridge.attach(ctx)
            val py = Python.getInstance().getModule(moduleName)
            val meta = JSONObject()
                .put("applicationId", BuildConfig.APPLICATION_ID)
                .put("versionName", BuildConfig.VERSION_NAME)
                .put("versionCode", BuildConfig.VERSION_CODE)
                .put("flavor", BuildConfig.FLAVOR)
            py.callAttr("configure", ctx.cacheDir.absolutePath, meta.toString())
            py
        }
    }

    override fun list(): List<Remote.Operation> {
        val arr = JSONArray(module.callAttr("list_tools_json").toString())
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                add(
                    Remote.Operation(
                        o.getString("name"),
                        o.getString("description"),
                        o.getJSONObject("inputSchema").toString(),
                    ),
                )
            }
        }
    }

    override fun invoke(op: Remote.Operation, args: String): String {
        if (moduleName == "local_mcp") {
            when (op.name) {
                "list_tool_providers", "list_servers" -> return McpSuiteBridge.listServers(ctx, args)
                "list_tools" -> return McpSuiteBridge.listTools(ctx, args)
                "search_tools" -> return McpSuiteBridge.searchTools(ctx, args)
            }
        }
        val current = list().single { it.name == op.name }
        check(current.schema == op.schema)
        val limit = if (moduleName == McpConfig.NEWTERMUX_MODULE) 100_000 else 6000
        return module.callAttr("call_tool", op.name, args).toString().take(limit)
    }

    private companion object {
        private val PY_LOCK = Any()
    }
}
