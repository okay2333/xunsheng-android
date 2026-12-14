package com.xunsheng.ce.data

import kotlinx.serialization.Serializable

/* ---------- 新概念第二册（可播放） ---------- */

@Serializable
data class Lesson(
    val title: String,
    val file: String = "",
    val lrc: String? = null
)

@Serializable
data class NceData(
    val base: String = "",
    val units: List<Lesson> = emptyList()
)

/* ---------- 四册课名（只有标题，一/三/四册用于手工记统计） ---------- */

@Serializable
data class BookUnit(val title: String = "")

@Serializable
data class BookInfo(
    val name: String = "",
    val units: List<BookUnit> = emptyList()
)

/* ---------- 雅思词汇 ---------- */

@Serializable
data class Word(
    val w: List<String>,
    val ipa: String = "",
    val pos: String = "",
    val zh: String = "",
    val ex: String = ""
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
    val goal: Int = 30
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
