package com.xunsheng.ce.data

/**
 * LRC 行格式：`[mm:ss.xx]English sentence | 中文翻译`
 */
data class LrcLine(
    val index: Int,
    val time: Double,
    val en: String,
    val zh: String
) {
    var end: Double = time
}

fun parseLrc(text: String?, durationSec: Double = 0.0): List<LrcLine> {
    if (text.isNullOrBlank()) return emptyList()
    val regex = Regex("""^\[(\d{1,2}):(\d{2}(?:\.\d+)?)](.*)$""")
    val list = ArrayList<LrcLine>()
    text.lineSequence().forEach { raw ->
        val m = regex.find(raw.trim()) ?: return@forEach
        val t = m.groupValues[1].toInt() * 60 + m.groupValues[2].toDouble()
        val body = m.groupValues[3].trim()
        if (body.isEmpty()) return@forEach
        val sep = body.indexOf(" | ")
        val en = if (sep >= 0) body.substring(0, sep).trim() else body
        val zh = if (sep >= 0) body.substring(sep + 3).trim() else ""
        list.add(LrcLine(list.size, t, en, zh))
    }
    list.sortBy { it.time }
    list.forEachIndexed { i, l ->
        l.end = if (i + 1 < list.size) list[i + 1].time
        else if (durationSec > 0) durationSec else l.time + 5.0
    }
    return list
}

fun fmtTime(sec: Double): String {
    val s = if (sec.isNaN() || sec < 0) 0 else sec.toInt()
    return "%02d:%02d".format(s / 60, s % 60)
}