package com.healthcare.elder.util

data class ParsedMedication(
    val name: String,
    val dose: String,
    val times: List<String>,
    val mealRelation: String,
    val raw: String,
)

data class ParsedOcr(
    val raw: String,
    val name: String,
    val spec: String,
    val instruction: String,
)

/** Heuristic parser for spoken medication instructions (Chinese, on-device speech result). */
object VoiceParse {
    private val cnDigits = mapOf(
        '零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
        '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9, '十' to 10,
    )

    private fun cnToInt(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        if (s.isEmpty()) return null
        if (s.length == 1) return cnDigits[s[0]]
        if (s[0] == '十') return 10 + (cnDigits[s.getOrNull(1)] ?: 0)
        if (s.length >= 2 && s[1] == '十') {
            val tens = cnDigits[s[0]] ?: return null
            val ones = if (s.length > 2) cnDigits[s[2]] ?: return null else 0
            return tens * 10 + ones
        }
        return null
    }

    private fun normalize(t: String): String {
        return t.replace("：", ":").replace("，", ",").replace("。", "。")
            .replace("零", "零").replace(Regex("（|\\(|\\)|）"), "")
    }

    fun parseMedication(rawText: String): ParsedMedication {
        val text = normalize(rawText.trim())
        val times = mutableListOf<String>()
        // explicit HH:mm
        Regex("(\\d{1,2})\\s*[:点时]\\s*(\\d{2}|半|一刻|三刻)?").findAll(text).forEach { m ->
            val hRaw = m.groupValues[1].toIntOrNull() ?: return@forEach
            val minRaw = m.groupValues[2]
            val min = when {
                minRaw == "半" -> 30
                minRaw == "一刻" -> 15
                minRaw == "三刻" -> 45
                minRaw.isBlank() -> 0
                else -> minRaw.toIntOrNull() ?: return@forEach
            }
            val start = m.range.first
            val prefix = text.take((start).coerceAtLeast(0)).takeLast(4)
            var h = hRaw
            if ((prefix.contains("下午") || prefix.contains("晚上") || prefix.contains("傍晚")) && h in 1..11) h += 12
            if (prefix.contains("中午") && h in 1..10) h += 12
            if (h in 0..23 && min in 0..59 && !text.substring(m.range).startsWith("片")) {
                val token = "%02d:%02d".format(h, min)
                if (token !in times) times += token
            }
        }
        // Chinese numeral hours like 早上八点半
        Regex("(早上|早晨|上午|中午|下午|晚上|睡前)?\\s*([一二两三四五六七八九十]{1,2})\\s*[点时]\\s*(半|一刻|三刻)?([一二三四五六七八九十]{1,2})?分?").findAll(text).forEach { m ->
            val period = m.groupValues[1]
            val h = cnToInt(m.groupValues[2]) ?: return@forEach
            val minText = m.groupValues[3]
            val min = when (minText) {
                "半" -> 30
                "一刻" -> 15
                "三刻" -> 45
                else -> if (m.groupValues[4].isNotBlank()) cnToInt(m.groupValues[4]) ?: 0 else 0
            }
            var hh = h
            if ((period.contains("下午") || period.contains("晚上")) && hh in 1..11) hh += 12
            if (period.contains("中午") && hh in 1..10) hh += 12
            if (hh in 0..23 && min in 0..59) {
                val token = "%02d:%02d".format(hh, min)
                if (token !in times) times += token
            }
        }
        // frequency phrases
        val freq = Regex("(一日|每天|每日|一天)\\s*([一二两三四五六七八九十\\d]+)\\s*次").find(text)
        var freqCount = freq?.groupValues?.get(2)?.let { cnToInt(it) }
        if (freqCount == null) {
            freqCount = when {
                text.contains("三次") || text.contains("3次") -> 3
                text.contains("两次") || text.contains("2次") -> 2
                text.contains("一次") || text.contains("1次") -> 1
                else -> null
            }
        }
        if (times.isEmpty() && freqCount != null) {
            when (freqCount) {
                1 -> times += "08:00"
                2 -> times += listOf("08:00", "20:00")
                3 -> times += listOf("08:00", "12:00", "18:00")
                4 -> times += listOf("08:00", "12:00", "18:00", "22:00")
            }
        }
        if (times.isEmpty() && (text.contains("睡前") || text.contains("晚上睡觉前"))) times += "21:00"
        val sortedTimes = times.distinct().sorted()

        val meal = when {
            text.contains("饭前") || text.contains("餐前") || text.contains("吃饭前") -> "饭前"
            text.contains("饭后") || text.contains("餐后") || text.contains("吃饭后") -> "饭后"
            text.contains("随餐") || text.contains("吃饭时") || text.contains("与饭同服") -> "随餐"
            text.contains("睡前") || text.contains("睡觉前") -> "睡前"
            else -> "不限"
        }

        val doseMatch = Regex("(\\d+(?:\\.\\d+)?|[半一二两三四五六七八九十]+)\\s*(片|粒|袋|支|毫升|ml|mL|毫克|mg|克|g|滴|喷|贴)").find(text)
        val dose = doseMatch?.let {
            val n = it.groupValues[1].let { s -> cnToInt(s)?.toString() ?: s }
            val unit = when (it.groupValues[2]) {
                "ml", "mL" -> "毫升"
                "mg" -> "毫克"
                "g" -> "克"
                else -> it.groupValues[2]
            }
            if (it.groupValues[1] == "半") "半${unit}" else "$n$unit"
        } ?: ""

        // Remove dose, time and frequency expressions to approximate the drug name.
        var name = text
        Regex("(一日|每天|每日|一天)\\s*([一二两三四五六七八九十\\d]+)\\s*次").findAll(name).forEach { name = name.replace(it.value, " ") }
        Regex("(早上|早晨|上午|中午|下午|晚上|睡前)?\\s*([一二两三四五六七八九十]{1,2}|\\d{1,2})\\s*[:点时]\\s*(\\d{2}|半|一刻|三刻)?([一二三四五六七八九十]{1,2})?分?").findAll(name).forEach {
            if (it.value.length <= 6) name = name.replace(it.value, " ")
        }
        Regex("\\d+(?:\\.\\d+)?\\s*(片|粒|袋|支|毫升|ml|mL|毫克|mg|克|g|滴|喷|贴)").findAll(name).forEach { name = name.replace(it.value, " ") }
        name = name.replace(Regex("饭前|饭后|餐前|餐后|随餐|睡前|服用|吃药|吃|口服|每次|每日|每天|一日|一日三次|三次|两次|一次|共|疗程"), " ")
            .replace(Regex("[，,。.;；:：\\s]+"), " ").trim()
        if (name.length > 18) name = name.substring(0, 18)
        return ParsedMedication(name.ifBlank { text.take(18) }, dose, sortedTimes, meal, rawText)
    }
}

/** Heuristic extraction of drug name / specification / usage from OCR text on a medicine box. */
object OcrParser {
    fun parse(raw: String): ParsedOcr {
        val lines = raw.split('\n').map { it.trim() }.filter { it.length >= 2 }
        val ignoreWords = listOf("国药准字", "批准文号", "生产日期", "有效期", "产品批号", "生产企业", "有限公司", "地址", "电话", "网址", "说明书", "请仔细阅读", "非处方药", "处方药", "OTC", "贮藏", "密封", "成分", "性状", "适应症", "不良反应", "禁忌", "注意事项", "规格", "用法用量", "包装", "执行标准")
        val formWords = listOf("片", "胶囊", "颗粒", "口服液", "丸", "滴丸", "缓释", "控释", "肠溶", "软膏", "乳膏", "滴眼液", "喷雾", "吸入", "注射液", "混悬液", "糖浆", "散", "贴")
        val specRegex = Regex("(\\d+(?:\\.\\d+)?\\s*(?:mg|g|μg|ug|ml|mL|毫克|克|微克|毫升)\\s*(?:[×xX*]\\s*\\d+\\s*(?:片|粒|袋|支|瓶|板|盒)?)?)")
        val spec = lines.firstNotNullOfOrNull { specRegex.find(it)?.value?.trim() } ?: ""

        val nameCandidates = lines.filter { line ->
            ignoreWords.none { line.contains(it) } &&
                line.length in 2..24 &&
                formWords.any { line.contains(it) } &&
                !line.contains("每") && !line.contains("用法") && !line.contains("口服")
        }.map { line ->
            // Strip trailing spec and common strength suffixes.
            line.replace(specRegex, "").replace(Regex("\\d+(?:\\.\\d+)?\\s*(?:mg|g|μg|ug|ml|mL|毫克|克|微克|毫升).*$"), "")
                .replace(Regex("^[\\s•·\\-]+|[\\s•·\\-]+$"), "").trim()
        }.filter { it.length >= 2 }
        val name = nameCandidates.minByOrNull { it.length } ?: lines.firstOrNull { l -> ignoreWords.none { l.contains(it) } && l.length in 2..20 }?.take(20) ?: ""

        val usageLine = lines.firstOrNull { it.contains("用法用量") || it.contains("口服") || (it.contains("每次") && it.contains("一日")) }
            ?: ""
        val instruction = usageLine.replace("用法用量", "").replace(Regex("^[:：\\s]+"), "").take(80)
        return ParsedOcr(raw = raw, name = name, spec = spec, instruction = instruction)
    }
}
