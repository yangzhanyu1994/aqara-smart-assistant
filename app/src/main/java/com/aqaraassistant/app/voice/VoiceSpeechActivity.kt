package com.aqaraassistant.app.voice

object VoiceSpeechActivity {

    /** ASR interim/final that counts as user speech (not ambient noise markers). */
    fun isValidAsrSpeech(raw: String): Boolean {
        val t = raw.trim()
        if (t.isEmpty()) return false
        if (VoiceDismissMatcher.isDismiss(t)) return true
        val letters = t.count { ch ->
            ch.isLetter() || ch in '\u4e00'..'\u9fff'
        }
        return letters >= 2
    }
}