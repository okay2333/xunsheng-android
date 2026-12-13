package com.nce.study.data

import kotlinx.serialization.Serializable

@Serializable
data class Lesson(
    val title: String,
    val file: String,
    val lrc: String? = null
)

@Serializable
data class NceData(
    val base: String,
    val units: List<Lesson>
)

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
    val words: List<Word>
) {
    val label: String get() = name.replace(Regex("^\\d+_"), "")
}

@Serializable
data class VocabData(val topics: List<Topic>)

@Serializable
data class LessonStat(val sec: Long = 0L, val count: Int = 0)

@Serializable
data class DayStat(val sec: Long = 0L, val count: Int = 0)

@Serializable
data class StatsData(
    val lessons: Map<String, LessonStat> = emptyMap(),
    val days: Map<String, DayStat> = emptyMap(),
    val goal: Int = 30
)