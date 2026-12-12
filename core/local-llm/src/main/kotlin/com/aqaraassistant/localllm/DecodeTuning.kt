package com.aqaraassistant.localllm

/** Compare the same one-token workload. A small or noisy win keeps the default. */
internal object DecodeTuning {
    fun candidates(limit: Int) = listOf(limit, 4, 3).distinct().filter { it in 2..limit }

    fun choose(limit: Int, samples: Map<Int, List<Long>>): Int {
        val times = candidates(limit).associateWith { threads ->
            val values = samples[threads] ?: return limit
            if (values.size < 4 || values.any { it <= 0L }) return limit
            val sorted = values.sorted()
            (sorted[1].toDouble() + sorted[2]) / 2
        }
        val best = times.minByOrNull { it.value } ?: return limit
        return if (best.value < times.getValue(limit) * 0.93) best.key else limit
    }
}
