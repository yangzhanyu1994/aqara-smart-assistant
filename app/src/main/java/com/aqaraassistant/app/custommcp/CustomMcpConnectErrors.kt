package com.aqaraassistant.app.custommcp

import java.net.SocketTimeoutException
import javax.net.ssl.SSLException

object CustomMcpConnectErrors {

    fun format(failure: Throwable): String {
        val chain = generateSequence(failure) { it.cause }.map { it.message.orEmpty() }.joinToString(" ")
        val text = "$chain ${failure.message.orEmpty()}".lowercase()
        return when {
            failure is SocketTimeoutException || "timeout" in text -> "连接超时，请检查网络或换用「自动」传输模式。"
            failure is SSLException || "ssl" in text || "certificate" in text -> "TLS/证书校验失败，请确认 URL 与服务端证书。"
            "401" in text || "unauthorized" in text -> "鉴权失败 (401)：请检查 Bearer Token 或 Header 凭据。"
            "403" in text || "forbidden" in text -> "服务端拒绝访问 (403)：凭据无效或权限不足。"
            "404" in text || "not found" in text -> "路径不存在 (404)：请确认 MCP URL 是否正确。"
            "405" in text && "sse" !in text -> "传输模式可能不匹配，请尝试「自动」或 SSE。"
            "json" in text || "parse" in text -> "服务端响应格式异常，可能不是 MCP 端点。"
            else -> "连接或 tools/list 失败：${failure.message?.take(120) ?: "请检查 URL、鉴权与传输模式。"}"
        }
    }
}