package com.aqaraassistant.app

internal object LocalChatPolicy {
    const val SYSTEM = "你是 Aqara 数字助手。用简短中文纯文本回答，要求详细时再展开。设备操作由应用在授权后执行，只能依据工具结果报告状态或成功。"

    private val capability = Regex("^(请)?(详细(说一下|说说|介绍一下)|介绍一下)?你(是谁|有什么(功能|用处)|能做什么|能帮我做什么|能(为我|帮我)?(承担|完成|做)(什么|哪些)(工作|事情|任务|事))$")
    private val chat = Regex("^(你好呀?|嗨|谢谢你?|早上好|晚安|你输出有点慢|你回复有点慢|讲个笑话|讲个故事|(?:请)?(?:帮我)?(?:写一[篇首段封]|翻译|润色|解释一下|科普一下|讲解一下).+)[。！!？?]?$")

    fun plainChat(prompt: String) = chat.matches(prompt.trim())

    fun capabilityReply(prompt: String, configured: Boolean, hasDevices: Boolean): String? {
        val question = prompt.trim().trimEnd('。', '？', '?', '！', '!').replace(" ", "").replace("，", "")
        if (!capability.matches(question)) return null
        val status = when {
            !configured -> "请先在设置中连接并授权 Aqara 账号，再同步设备。"
            !hasDevices -> "当前设备列表为空，请先同步设备并检查授权。"
            else -> "可以试试问我“家里哪些灯还开着？”"
        }
        val details = if ("详细" in question) {
            "例如，你可以说“打开客厅灯”“把卧室灯调到一半亮度”，或让我运行已配置的场景。能否执行取决于设备支持和授权，结果以实际回读为准。"
        } else ""
        return "我是 Aqara 数字助手，可以回答问题、写作、翻译，也能通过应用查询已授权的设备、控制灯光和运行场景。$details$status"
    }
}
