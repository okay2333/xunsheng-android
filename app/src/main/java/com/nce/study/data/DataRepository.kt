package com.nce.study.data

import android.content.Context
import kotlinx.serialization.json.Json

/**
 * 数据都打包在 assets 里：nce2.json（96 课字幕）与 words.json（22 话题 / 3671 词）。
 */
object DataRepository {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var nceCache: NceData? = null

    @Volatile
    private var vocabCache: VocabData? = null

    fun nce(context: Context): NceData = nceCache ?: synchronized(this) {
        nceCache ?: json.decodeFromString<NceData>(
            context.assets.open("nce2.json").bufferedReader().use { it.readText() }
        ).also { nceCache = it }
    }

    fun vocab(context: Context): VocabData = vocabCache ?: synchronized(this) {
        vocabCache ?: json.decodeFromString<VocabData>(
            context.assets.open("words.json").bufferedReader().use { it.readText() }
        ).also { vocabCache = it }
    }

    fun audioUrl(base: String, file: String): String =
        "$base/${java.net.URLEncoder.encode(file, "UTF-8").replace("+", "%20")}.mp3"
}