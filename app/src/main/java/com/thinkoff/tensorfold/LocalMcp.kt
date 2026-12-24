package com.thinkoff.tensorfold

import android.content.Context
import com.chaquo.python.PyObject
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import org.json.JSONArray
import org.json.JSONObject

/** In-process MCP through Chaquopy [local_mcp] (same contract as [Remote]). */
class LocalMcp(override val url: String, private val ctx: Context) : McpLink {
    init {
        require(url.startsWith("local://")) { "bad local MCP url" }
    }

    private val module: PyObject by lazy {
        synchronized(PY_LOCK) {
            if (!Python.isStarted()) {
                Python.start(AndroidPlatform(ctx.applicationContext))
            }
            val py = Python.getInstance().getModule("local_mcp")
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
        val current = list().single { it.name == op.name }
        check(current.schema == op.schema)
        return module.callAttr("call_tool", op.name, args).toString().take(6000)
    }

    private companion object {
        private val PY_LOCK = Any()
    }
}