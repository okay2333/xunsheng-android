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

    /** 词库里的词：点句中单词先用它匹配，命中就不用联网 */
    fun findWord(ctx: Context, raw: String): Word? {
        val q = raw.lowercase()
            .replace(Regex("[^a-z'\\u2019-]"), "")
            .removeSuffix("'s").removeSuffix("\u2019s")
        if (q.isEmpty()) return null
        return vocab(ctx).topics.asSequence()
            .flatMap { it.words.asSequence() }
            .firstOrNull { w -> w.w.any { it.lowercase() == q } }
    }

    // ---------- 音频本地缓存 ----------
    // 每课 mp3 只有几百 KB～几 MB，首次点开就存到缓存里；
    // 之后单句循环 / 拖动全是本地 seek，不再靠网络，循环不会因为一次 Range 失败就停住。

    private fun audioDir(ctx: Context): File = File(ctx.cacheDir, "audio").apply { mkdirs() }

    private fun audioName(book: Int, file: String): String =
        "$book-" + file.replace(Regex("[^A-Za-z0-9._-]"), "_")

    /**
     * 有缓存就返回本地文件。除了 >8KB，还要跟下载时记下的 Content-Length 对上：
     * 以前只判大小，一次断流留下的半截文件会被当成好的，之后每次播到断点就报错、永远播不动。
     */
    fun cachedAudio(ctx: Context, book: Int, file: String): File? {
        val dir = audioDir(ctx)
        val f = File(dir, audioName(book, file) + ".mp3")
        if (f.length() <= 8192) return null
        val meta = File(dir, audioName(book, file) + ".len")
        if (meta.exists()) {
            val want = runCatching { meta.readText().trim().toLong() }.getOrDefault(-1L)
            if (want > 0 && f.length() != want) {
                f.delete(); meta.delete()
                return null
            }
        }
        return f
    }

    /** 丢掉某一课的缓存（播放报错时调用） */
    fun dropCache(ctx: Context, book: Int, file: String) {
        runCatching {
            val dir = audioDir(ctx)
            val n = audioName(book, file)
            File(dir, "$n.mp3").delete()
            File(dir, "$n.len").delete()
        }
    }

    fun dropAllCache(ctx: Context): Int = runCatching {
        val dir = audioDir(ctx)
        var n = 0
        dir.listFiles()?.forEach { if (it.delete()) n++ }
        n
    }.getOrDefault(0)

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
        // 有 Content-Length 就必须长度对得上，否则算下载没完成
        val want = conn.contentLengthLong
        if (want > 0 && tmp.length() != want) {
            tmp.delete()
            return null
        }
        dst.delete()
        if (!tmp.renameTo(dst)) {
            tmp.delete()
            return null
        }
        if (want > 0) File(dir, audioName(book, file) + ".len").writeText(want.toString())
        dst
    }.getOrNull()

    /** 课文音频（自建镜像，按册 + 课序编号）：nce/2/15.mp3 */
    fun nceMirror(book: Int, index: Int): String =
        "https://cdn.jsdelivr.net/gh/okay2333/xunsheng-audio/nce/$book/%02d.mp3".format(index)

    fun nceMirrorPages(book: Int, index: Int): String =
        "https://okay2333.github.io/xunsheng-audio/nce/$book/%02d.mp3".format(index)

    /** 同一地址的 http 版本：个别网络下 https 证书 / 握手有问题时用它兜底 */
    fun audioUrlHttp(base: String, file: String): String =
        audioUrl(base, file).replaceFirst("https://", "http://")

    fun audioUrl(base: String, file: String): String =
        "$base/" + java.net.URLEncoder.encode(file, "UTF-8").replace("+", "%20") + ".mp3"

    /** 课名去掉前面的序号："01.A Private Conversation" → "A Private Conversation" */
    fun shortTitle(title: String): String {
        val i = title.indexOf('.')
        val s = if (i in 0..3) title.substring(i + 1) else title
        return s.trim().ifEmpty { title }
    }
}
