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

// Transport feasibility only. The test supplies a local reference endpoint.
object TimeProbe {
    @JvmStatic fun run(url: String, timezone: String): String = runBlocking {
        val http = HttpClient(OkHttp) {
            install(SSE)
            followRedirects = false
            engine { config { retryOnConnectionFailure(false); followRedirects(false); followSslRedirects(false) } }
        }
        val client = Client(clientInfo = Implementation(name="LocalFrontierTest",version="0.1"))
        try {
            withTimeout(15000L) {
                client.connect(StreamableHttpClientTransport(client = http, url = url))
                val time = client.listTools().tools.single { it.name == "get_current_time" }
                val result = client.callTool(time.name, mapOf("timezone" to timezone))
                check(result.isError != true)
                result.content.filterIsInstance<TextContent>().joinToString { it.text }
            }
        } finally {
            try { client.close() } finally { http.close() }
        }
    }
}
