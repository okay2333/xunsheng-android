package com.xunsheng.ce.data

import android.content.Context
import kotlinx.serialization.json.Json

/**
 * 数据都打包在 assets 里：
 *  - nce2.json   96 课字幕（第二册，可播放）
 *  - words.json  22 话题 / 3671 词
 *  - books.json  四册课名（统计里按册记账用）
 */
object DataRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    private var nceCache: NceData? = null

    @Volatile
    private var vocabCache: VocabData? = null

    @Volatile
    private var booksCache: Map<String, BookInfo>? = null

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

    /** 四册课名；读不到时退化成「只有第二册」 */
    fun books(context: Context): Map<String, BookInfo> = booksCache ?: synchronized(this) {
        booksCache ?: runCatching {
            json.decodeFromString<Map<String, BookInfo>>(
                context.assets.open("books.json").bufferedReader().use { it.readText() }
            )
        }.getOrElse {
            val n2 = nce(context)
            mapOf(
                "2" to BookInfo("第二册", n2.units.map { u -> BookUnit(u.title) })
            )
        }.also { booksCache = it }
    }

    /** 某一册的课名列表 */
    fun unitsOf(context: Context, book: Int): List<String> =
        books(context)[book.toString()]?.units?.map { it.title } ?: emptyList()

    fun bookName(context: Context, book: Int): String =
        books(context)[book.toString()]?.name ?: "第${book}册"

    fun audioUrl(base: String, file: String): String =
        "$base/${java.net.URLEncoder.encode(file, "UTF-8").replace("+", "%20")}.mp3"

    /** 课名去掉前面的序号："01.A Private Conversation" → "A Private Conversation" */
    fun shortTitle(title: String): String {
        val i = title.indexOf('.')
        val s = if (i in 0..3) title.substring(i + 1) else title
        return s.trim().ifEmpty { title }
    }
}
