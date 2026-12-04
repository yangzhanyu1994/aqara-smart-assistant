package com.aqaraassistant.voice

/** Per-turn plain text segmenter; no input survives the turn or enters logs. */
class SpokenSentenceBuffer(
    private val totalLimit: Int = 1200,
    private val segmentLimit: Int = 160,
) {
    init {
        require(segmentLimit in 8..totalLimit && totalLimit <= 1200)
    }

    private val pending = StringBuilder()
    private var seen = 0
    private var spoken = false
    private var finished = false

    fun add(delta: String): List<String> {
        check(!finished)
        require(delta.length <= totalLimit - seen) { "Voice response exceeds its permitted size" }
        seen += delta.length
        val ready = mutableListOf<String>()
        for (character in delta) {
            pending.append(character)
            if (character in "。！？!?；;\n") take(pending.length, ready)
            else if (pending.length >= segmentLimit && !Character.isHighSurrogate(character)) {
                take(pending.length, ready)
            }
        }
        return ready
    }

    fun finish(): List<String> {
        check(!finished)
        finished = true
        val ready = mutableListOf<String>()
        take(pending.length, ready)
        check(spoken) { "Voice response contains no speakable text" }
        return ready
    }

    private fun take(end: Int, ready: MutableList<String>) {
        val text = pending.substring(0, end).trim()
        pending.delete(0, end)
        if (text.any { !it.isWhitespace() && it !in "。！？!?；;" }) {
            ready.add(text)
            spoken = true
        }
    }
}
