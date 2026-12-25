package com.thinkoff.tensorfold

import android.content.Context

/** HTTP remote or on-device MCP (no socket, no adb reverse). */
interface McpLink {
    val url: String
    fun list(): List<Remote.Operation>
    fun invoke(op: Remote.Operation, args: String): String
}

object McpLinks {
    @JvmStatic
    fun open(url: String, secret: String, app: Context?): McpLink {
        val entry = McpConfig.parseSpec(url, secret)
        if (entry.isStdio()) {
            val ctx = app ?: throw IllegalArgumentException("in-process MCP needs application context")
            return LocalMcp(entry.spec(), ctx)
        }
        return Remote(entry.url!!, secret.ifEmpty { entry.token })
    }
}
