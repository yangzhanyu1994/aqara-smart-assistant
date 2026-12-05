package com.aqaraassistant.app.voice

object VoiceDismissMatcher {

    private val chinesePhrases = listOf(
        "退下吧",
        "退下",
        "没事了谢谢",
        "没事了",
        "没事啦",
        "就这样吧",
        "挂了吧",
        "挂断吧",
        "结束吧",
        "先这样吧",
    )

    private val englishPhrases = listOf(
        "dismiss",
        "that's all",
        "that is all",
        "nothing else",
        "hang up",
        "end call",
        "goodbye",
        "bye bye",
    )

    fun isDismiss(raw: String): Boolean {
        val normalized = normalize(raw)
        if (normalized.isEmpty()) return false
        if (chinesePhrases.any { normalized == normalize(it) || normalized.contains(normalize(it)) }) return true
        if (englishPhrases.any { normalized == it || normalized.contains(it) }) return true
        return false
    }

    internal fun normalize(raw: String): String = raw.trim()
        .lowercase()
        .replace(Regex("[\\s，。！？,.!?；;：:\"'「」【】]+"), "")
}