package com.xunsheng.ce.data

import android.content.Context
import java.io.File
import kotlinx.serialization.json.Json

/**
 * 数据都打包在 assets 里：
 *  - nces.json   四册全部课文（72 + 96 + 60 + 48 课）与逐句字幕
 *  - words.json  22 话题 / 3671 词
 */
object DataRepository {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    @Volatile
    private var libCache: NceLib? = null

    @Volatile
    private var vocabCache: VocabData? = null

    /** 四册全部课文 + 逐句字幕 */
    fun lib(context: Context): NceLib = libCache ?: synchronized(this) {
        libCache ?: json.decodeFromString<NceLib>(
            context.assets.open("nces.json").bufferedReader().use { it.readText() }
        ).also { libCache = it }
    }

    fun units(context: Context, book: Int): List<Lesson> =
        lib(context).books[book.toString()]?.units ?: emptyList()

    fun bookName(context: Context, book: Int): String =
        lib(context).books[book.toString()]?.name ?: "第${book}册"

    fun base(context: Context): String = lib(context).base

    /** 参考项目的整章朗读音频（一章一段，单词和例句连着读） */
    fun chapterUrl(topic: String): String =
        "https://okay2333.github.io/my-ielts/vocabulary/audio/" +
            java.net.URLEncoder.encode(topic, "UTF-8").replace("+", "%20") + ".mp3"

    fun vocab(context: Context): VocabData = vocabCache ?: synchronized(this) {
        vocabCache ?: json.decodeFromString<VocabData>(
            context.assets.open("words.json").bufferedReader().use { it.readText() }
        ).also { vocabCache = it }
    }

    // ---------- 音频本地缓存 ----------
    // 每课 mp3 只有几百 KB～几 MB，首次点开就存到缓存里；
    // 之后单句循环 / 拖动全是本地 seek，不再靠网络，循环不会因为一次 Range 失败就停住。

    private fun audioDir(ctx: Context): File = File(ctx.cacheDir, "audio").apply { mkdirs() }

    private fun audioName(book: Int, file: String): String =
        "$book-" + file.replace(Regex("[^A-Za-z0-9._-]"), "_")

    /** 有缓存就返回本地文件（>8KB 才算完整） */
    fun cachedAudio(ctx: Context, book: Int, file: String): File? {
        val f = File(audioDir(ctx), audioName(book, file) + ".mp3")
        return if (f.length() > 8192) f else null
    }

    /** 阻塞下载，返回落盘文件；失败返回 null（调用方继续用在线地址） */
    fun downloadAudio(ctx: Context, book: Int, url: String, file: String): File? = runCatching {
        val dir = audioDir(ctx)
        val dst = File(dir, audioName(book, file) + ".mp3")
        if (dst.length() > 8192) return dst
        val tmp = File(dir, audioName(book, file) + ".part")
        tmp.delete()
        val conn = (java.net.URL(url).openConnection() as java.net.HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 20000
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { input -> tmp.outputStream().use { out -> input.copyTo(out) } }
        } finally {
            conn.disconnect()
        }
        if (tmp.length() <= 8192) {
            tmp.delete()
            return null
        }
        dst.delete()
        if (!tmp.renameTo(dst)) {
            tmp.delete()
            return null
        }
        dst
    }.getOrNull()

    fun audioUrl(base: String, file: String): String =
        "$base/" + java.net.URLEncoder.encode(file, "UTF-8").replace("+", "%20") + ".mp3"

    /** 课名去掉前面的序号："01.A Private Conversation" → "A Private Conversation" */
    fun shortTitle(title: String): String {
        val i = title.indexOf('.')
        val s = if (i in 0..3) title.substring(i + 1) else title
        return s.trim().ifEmpty { title }
    }
}
