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
        val u = url.trim()
        if (u.startsWith("local://")) {
            val ctx = app ?: throw IllegalArgumentException("local MCP needs application context")
            return LocalMcp(u, ctx)
        }
        return Remote(u, secret)
    }
}