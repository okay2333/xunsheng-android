package com.xunsheng.ce.data

import kotlinx.serialization.Serializable

/* ---------- 新概念英语四册（都有音频和逐句字幕） ---------- */

@Serializable
data class Lesson(
    val title: String,
    val file: String = "",
    val lrc: String? = null
)

@Serializable
data class NceBook(
    val name: String = "",
    val units: List<Lesson> = emptyList()
)

@Serializable
data class NceLib(
    val base: String = "",
    val books: Map<String, NceBook> = emptyMap()
)

/* ---------- 雅思词汇 ---------- */

@Serializable
data class Word(
    val w: List<String>,
    val ipa: String = "",
    val pos: String = "",
    val zh: String = "",
    val ex: String = "",
    /** 例句音频序号（1..3671，对应 xunsheng-audio/s/<si>.mp3） */
    val si: Int = 0
) {
    val head: String get() = w.firstOrNull() ?: ""
    val display: String get() = w.joinToString(" / ")
}

@Serializable
data class Topic(
    val name: String,
    val words: List<Word> = emptyList()
) {
    val label: String get() = name.replace(Regex("^\\d+_"), "")
}

@Serializable
data class VocabData(val topics: List<Topic> = emptyList())

/* ---------- 统计 ---------- */

@Serializable
data class LessonStat(val sec: Long = 0L, val count: Int = 0)

@Serializable
data class DayStat(val sec: Long = 0L, val count: Int = 0)

@Serializable
data class StatsData(
    /** key 形如 "2-15"，即「册-课」 */
    val lessons: Map<String, LessonStat> = emptyMap(),
    val days: Map<String, DayStat> = emptyMap(),
    val goal: Int = 30,
    /** 精听（走遍美国）：key 形如 "5-2"，即「集-幕」 */
    val fam: Map<String, LessonStat> = emptyMap()
)

fun statKey(book: Int, index: Int): String = "$book-$index"

/** 把 "2-15" 解回 (2, 15)；兼容早期只存课号的 "15" */
fun parseStatKey(key: String): Pair<Int, Int>? {
    val parts = key.split("-")
    return when (parts.size) {
        2 -> {
            val b = parts[0].toIntOrNull()
            val i = parts[1].toIntOrNull()
            if (b != null && i != null) b to i else null
        }
        1 -> parts[0].toIntOrNull()?.let { 2 to it }
        else -> null
    }
}
