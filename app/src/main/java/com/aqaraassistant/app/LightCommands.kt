package com.aqaraassistant.app

/** Parses a bounded single-light request; only a matching model proposal may execute. */
internal object LightCommands {
    data class Command(val target: String, val power: String? = null, val percent: Int? = null, val kelvin: Int? = null)
    data class Focus(val id: String, val target: String, val time: Long, val brightness: Int?, val previous: Int?)
    data class Candidate(val id: String, val room: String, val names: List<String>)

    private val power = Regex("(打开|开启|关闭|关掉)(.{1,32})")
    private val suffix = Regex("(?:把|将)(.{1,32}?)(打开|开启|关闭|关掉)")
    private val level = Regex("(?:把|将)?(.{1,32}?)(亮度|色温)?(?:调到|调至|设为)([0-9]{1,4})(%|％|K|k|开尔文)")
    private val unsafe = Regex("所有|全部|全屋|全家|都|不要|不|别|除|如果|再|然后|和|以及|分钟|小时|定时|每天|明天|今天|晚上|早上|记住|同时|或者|还是|吗|[，,。！？?!、；;]")
    private val punctuation = Regex("[。！!]+$")
    private fun clean(text: String) = text.trim().replace(" ", "").replace(punctuation, "")

    // Commas are accepted only between one explicit light and fully labelled settings.
    private val setting = Regex("(亮度|色温)(?:调到|调至|设为|设置为)?([0-9]{1,4})(%|％|K|k|开尔文)")

    private fun turnOnWithSettings(s: String): Command? {
        val fields = s.split('，', ',')
        if (fields.size !in 2..3 || fields.any { unsafe.containsMatchIn(it) }) return null
        val (verb, target) = power.matchEntire(fields.first())?.destructured ?: return null
        if (verb !in listOf("打开", "开启") || "灯" !in target || power.containsMatchIn(target)) return null
        var percent: Int? = null
        var kelvin: Int? = null
        for (field in fields.drop(1)) {
            val (label, digits, unit) = setting.matchEntire(field)?.destructured ?: return null
            val value = digits.toInt()
            when {
                label == "亮度" && percent == null && unit in listOf("%", "％") && value in 1..100 -> percent = value
                label == "色温" && kelvin == null && unit in listOf("K", "k", "开尔文") && value in 2700..6500 -> kelvin = value
                else -> return null
            }
        }
        return Command(target, "on", percent, kelvin)
    }

    fun parse(text: String): Command? {
        val s = clean(text).removePrefix("请").removePrefix("帮我")
        if (s.length > 50) return null
        if ('，' in s || ',' in s) return turnOnWithSettings(s)
        if (unsafe.containsMatchIn(s)) return null
        val match = power.matchEntire(s) ?: suffix.matchEntire(s)
        if (match != null) {
            val (a, b) = match.destructured
            val (verb, name) = if (s.startsWith("把") || s.startsWith("将")) b to a else a to b
            return Command(name, if (verb == "打开" || verb == "开启") "on" else "off")
        }
        val (name, attribute, value, unit) = level.matchEntire(s)?.destructured ?: return null
        val n = value.toInt()
        return when {
            unit in listOf("%", "％") && attribute != "色温" && n in 1..100 -> Command(name, percent = n)
            unit !in listOf("%", "％") && attribute != "亮度" && n in 2700..6500 -> Command(name, kelvin = n)
            else -> null
        }
    }

    private val relative = setOf("暗一点", "低一点", "亮一点", "高一点", "调暗一点", "调亮一点",
        "暖一点", "冷一点", "换成暖光", "恢复刚才的亮度", "还是刚才那个亮度")
    fun isRelative(text: String) = clean(text).removePrefix("再") in relative
    fun follow(text: String, last: Focus?, now: Long): Command? {
        if (last == null || now - last.time !in 0L..90_000L || !isRelative(text)) return null
        val s = clean(text).removePrefix("再")
        return when (s) {
            "暖一点", "换成暖光" -> Command(last.target, kelvin = 3000)
            "冷一点" -> Command(last.target, kelvin = 5500)
            "恢复刚才的亮度", "还是刚才那个亮度" -> Command(last.target, percent = last.previous ?: return null)
            else -> {
                val step = if ('亮' in s || '高' in s) 10 else -10
                Command(last.target, percent = ((last.brightness ?: return null) + step).coerceIn(1, 100))
            }
        }
    }

    private fun norm(value: String) = value.lowercase().replace(" ", "").replace("的", "")
        .replace("大厅", "客厅").replace("大灯", "主灯").replace("氛围灯", "灯带")

    /** Room and type are constraints. A room match alone cannot select a device. */
    fun resolve(query: String, devices: List<Candidate>, exact: Boolean = false): String? {
        val q = norm(query)
        if (q.isBlank()) return null
        val room = devices.map { norm(it.room) }.filter { it.isNotBlank() && q.startsWith(it) }
            .maxByOrNull { it.length }.orEmpty()
        val target = q.removePrefix(room)
        if (target.isEmpty()) return null
        val matches = devices.mapNotNull { d ->
            if (room.isNotEmpty() && norm(d.room) != room) return@mapNotNull null
            val score = d.names.maxOfOrNull { name ->
                val n = norm(name).removePrefix(norm(d.room))
                when {
                    n == target -> 100
                    !exact && n.contains(target) -> 70
                    else -> 0
                }
            } ?: 0
            if (score > 0) d.id to score else null
        }
        val best = matches.maxOfOrNull { it.second } ?: return null
        return matches.singleOrNull { it.second == best }?.first
    }
}
