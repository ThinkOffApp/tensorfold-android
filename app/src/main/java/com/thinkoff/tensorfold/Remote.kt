package com.thinkoff.tensorfold

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.sse.SSE
import io.modelcontextprotocol.kotlin.sdk.client.Client
import io.modelcontextprotocol.kotlin.sdk.client.StreamableHttpClientTransport
import io.modelcontextprotocol.kotlin.sdk.types.Implementation
import io.modelcontextprotocol.kotlin.sdk.types.TextContent
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

import kotlinx.serialization.json.*
import io.modelcontextprotocol.kotlin.sdk.types.*
import io.ktor.client.request.header

class Remote(override val url:String,private val secret:String) : McpLink {
    class Operation(val name:String,val description:String,val schema:String)
    init {
        val u=java.net.URI(url)
        require(u.scheme in listOf("https","http") && u.host!=null && u.rawUserInfo==null && u.fragment==null)
        require(secret.all { it.code in 33..126 })
    }
    private fun <T> session(block:suspend (Client)->T):T = runBlocking {
        val http = HttpClient(OkHttp) {
            install(SSE)
            followRedirects=false
            engine { config { retryOnConnectionFailure(false); followRedirects(false); followSslRedirects(false) } }
        }
        val c=Client(clientInfo=Implementation(name="LocalFrontier",version="0.6"))
        try {
            withTimeout(30000L) {
                c.connect(StreamableHttpClientTransport(client=http,url=url,requestBuilder={
                    if(secret.isNotEmpty()) header("Authorization","Bearer $secret")
                }))
                block(c)
            }
        } finally {try { c.close() } finally { http.close() }}
    }
    private suspend fun catalog(c:Client)=c.listTools().tools.map {
        Operation(it.name,it.description.orEmpty().take(500),Json.encodeToString(it.inputSchema))
    }
    override fun list()=session {catalog(it)}
    override fun invoke(op:Operation,args:String):String=session { c ->
        val current=catalog(c).single {it.name==op.name}
        check(current.schema==op.schema)
        val obj=Json.parseToJsonElement(args).jsonObject
        val response=c.callTool(CallToolRequest(CallToolRequestParams(name=op.name,arguments=obj)))
        val text=response.content.filterIsInstance<TextContent>().joinToString("\n"){it.text}
        val body = ToolResult.transport(text.ifBlank { response.structuredContent?.toString().orEmpty() })
        // MCP execution errors are tool results. The caller can inspect them and correct the arguments.
        when {
            response.isError == true -> "Tool error: " + body.ifBlank { "No details returned." }
            body.isBlank() && response.content.any { it !is TextContent } ->
                "Tool returned non-text content that this client cannot display."
            else -> body
        }
    }
}
