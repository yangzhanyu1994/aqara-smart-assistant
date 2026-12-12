package com.aqaraassistant.app

import com.aqaraassistant.agent.ToolSelector
import kotlin.test.*

class LocalChatPolicyTest {
    @Test fun capabilityAnswersReflectAccountAndDeviceState() {
        val q = "你能承担哪些工作？"
        assertTrue(LocalChatPolicy.capabilityReply(q, false, true)!!.contains("授权 Aqara"))
        assertTrue(LocalChatPolicy.capabilityReply(q, true, false)!!.contains("列表为空"))
        val detail = LocalChatPolicy.capabilityReply("详细说一下你能为我完成哪些工作", true, true)!!
        assertTrue("客厅灯" in detail && "Aqara" in detail)
        assertNull(LocalChatPolicy.capabilityReply("你能做什么，打开灯", true, true))
    }

    @Test fun onlyExplicitChatSkipsTools() {
        fun plain(text: String) = LocalChatPolicy.plainChat(text) && !ToolSelector.mayNeedTools(text)
        assertTrue(plain("你好"))
        assertTrue(plain("帮我写一首春天的诗"))
        for (text in listOf("再暗一点", "你好，打开客厅灯", "写一段自动化", "解释一下今天的天气", "翻译并记住昵称", "现在几点")) {
            assertFalse(plain(text), text)
        }
    }
}
