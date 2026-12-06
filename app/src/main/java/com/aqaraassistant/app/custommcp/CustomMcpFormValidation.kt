package com.aqaraassistant.app.custommcp

data class CustomMcpDraftValidation(
    val profile: CustomMcpServerProfile?,
    val nameError: String?,
    val urlError: String?,
    val headerError: String?,
    val secretError: String?,
) {
    val canSave: Boolean
        get() = profile != null && nameError == null && urlError == null && headerError == null && secretError == null
}

object CustomMcpFormValidation {

    fun normalizeUrl(raw: String): String = raw.trim().trimEnd('/')

    fun validate(
        id: String,
        displayName: String,
        endpointUrl: String,
        transport: CustomMcpTransport,
        authType: CustomMcpAuthType,
        customHeaderName: String,
        enabled: Boolean,
        tools: Map<String, Boolean>,
        secretInput: String,
        editingExisting: Boolean,
        clearSecret: Boolean,
    ): CustomMcpDraftValidation {
        val name = displayName.trim()
        val url = normalizeUrl(endpointUrl)
        val nameError = when {
            name.isBlank() -> "请填写服务名称"
            name.length > 64 -> "名称不能超过 64 个字符"
            else -> null
        }
        val urlError = validateUrl(url)
        val headerError = when (authType) {
            CustomMcpAuthType.CUSTOM_HEADER -> validateHeaderName(customHeaderName)
            else -> null
        }
        val secretTrim = secretInput.trim()
        val secretError = when {
            authType == CustomMcpAuthType.NONE -> null
            clearSecret -> null
            secretTrim.isNotEmpty() -> null
            editingExisting -> null
            else -> "请填写鉴权凭据"
        }
        val profile = if (nameError != null || urlError != null || headerError != null) {
            null
        } else {
            CustomMcpServerProfile.create(
                id = id,
                displayName = name.ifBlank { "MCP" },
                endpointUrl = url,
                transport = transport,
                authType = authType,
                customHeaderName = customHeaderName,
                enabled = enabled,
                tools = tools,
            )
        }
        return CustomMcpDraftValidation(
            profile = profile,
            nameError = nameError,
            urlError = urlError,
            headerError = headerError,
            secretError = secretError,
        )
    }

    fun validateUrl(url: String): String? {
        if (url.isBlank()) return "请填写 HTTPS 地址"
        if (!url.startsWith("https://", ignoreCase = true)) return "须以 https:// 开头"
        if (url.contains(' ')) return "URL 不能包含空格"
        if (url.length > 512) return "URL 过长"
        val unsafe = Regex("https://[^\\s\"<>]+")
        if (!unsafe.matches(url)) return "URL 含有非法字符"
        return null
    }

    fun validateHeaderName(raw: String): String? {
        val name = raw.trim()
        if (name.isBlank()) return "请填写 Header 名称"
        if (!Regex("[A-Za-z0-9_-]{1,64}").matches(name)) return "Header 名称仅允许字母、数字、-、_"
        return null
    }

    fun authTypeLabel(type: CustomMcpAuthType): String = when (type) {
        CustomMcpAuthType.NONE -> "无"
        CustomMcpAuthType.BEARER -> "Bearer Token"
        CustomMcpAuthType.CUSTOM_HEADER -> "自定义 Header"
    }

    fun transportLabel(transport: CustomMcpTransport): String = when (transport) {
        CustomMcpTransport.STREAMABLE_HTTP -> "Streamable HTTP"
        CustomMcpTransport.SSE -> "SSE"
        CustomMcpTransport.AUTO -> "自动"
    }
}