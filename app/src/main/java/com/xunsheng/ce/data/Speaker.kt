package com.xunsheng.ce.data

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Collections
import java.util.concurrent.Executors

/**
 * 单词 / 例句 / 整章发音（单一方案：神经音色 + 本机缓存，不接任何第三方 TTS 的 key）。
 *
 * - 单词：有道词典真人录音 dict.youdao.com/dictvoice
 * - 例句：预先用微软神经音色合成好的整句 mp3（真人质感），见 sentUrls()
 *         音频一出现在视野里就在后台拉进本机缓存，点的时候读本地文件，零等待
 * - 整章朗读：参考项目提供的整章 mp3
 */
class Speaker(context: Context) {

    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var mp: MediaPlayer? = null

    /** true = 英音，false = 美音（默认美音） */
    var uk: Boolean by mutableStateOf(false)

    /** 界面提示（null = 不显示） */
    var status: String? by mutableStateOf(null)

    /* ---------- 例句音频的本地预缓存 ---------- */
    private val sentDir: File = File(app.cacheDir, "sent").apply { mkdirs() }
    private val sentPool = Executors.newFixedThreadPool(2)
    private val sentInflight: MutableSet<Int> = Collections.synchronizedSet(HashSet())

    private fun sentFile(si: Int) = File(sentDir, "$si.mp3")

    private fun sentCached(si: Int): File? {
        val f = sentFile(si)
        return if (f.length() > 1200) f else null
    }

    /** 例句音频的三个地址：GitHub 原始文件 → jsDelivr 加速 → GitHub Pages */
    private fun sentUrls(si: Int) = listOf(
        "https://raw.githubusercontent.com/okay2333/xunsheng-audio/master/s/$si.mp3",
        "https://cdn.jsdelivr.net/gh/okay2333/xunsheng-audio@master/s/$si.mp3",
        "https://okay2333.github.io/xunsheng-audio/s/$si.mp3"
    )

    /** 后台预取例句音频；已缓存或正在下载就跳过 */
    fun prefetch(si: Int) {
        if (si <= 0 || sentCached(si) != null) return
        if (!sentInflight.add(si)) return
        sentPool.execute {
            try {
                for (u in sentUrls(si)) {
                    if (fetchTo(u, sentFile(si))) return@execute
                }
            } catch (_: Throwable) {
            } finally {
                sentInflight.remove(si)
            }
        }
    }

    private fun fetchTo(url: String, dst: File): Boolean = runCatching {
        val tmp = File(dst.parentFile, dst.name + ".part")
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 3500
            readTimeout = 8000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0")
        }
        try {
            if (conn.responseCode !in 200..299) return@runCatching false
            conn.inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
        } finally {
            conn.disconnect()
        }
        if (tmp.length() <= 1200) {
            tmp.delete()
            return false
        }
        dst.delete()
        tmp.renameTo(dst)
    }.getOrDefault(false)

    /* ---------- 批量下载全部例句（可暂停 / 继续 / 取消，断点续传） ---------- */
    /** 已下好多少条（含之前就有的） */
    var bulkDone: Int by mutableStateOf(0)
        private set
    /** 一共多少条 */
    var bulkTotal: Int by mutableStateOf(0)
        private set
    /** 这一轮下载失败的条数 */
    var bulkFailed: Int by mutableStateOf(0)
        private set
    /** 正在下载 */
    var bulkRunning: Boolean by mutableStateOf(false)
        private set
    /** 已暂停（可继续） */
    var bulkPaused: Boolean by mutableStateOf(false)
        private set
    /** 结束后的提示（失败 / 取消 / 下完） */
    var bulkNote: String? by mutableStateOf(null)
        private set

    @Volatile
    private var bulkCancel = false
    @Volatile
    private var bulkPause = false

    private fun countCached(total: Int): Int {
        var n = 0
        for (i in 1..total) if (sentCached(i) != null) n++
        return n
    }

    /** 统计当前已缓存条数（给界面显示进度） */
    fun refreshBulkCount(total: Int) {
        bulkTotal = total
        if (!bulkRunning) bulkDone = countCached(total)
    }

    /** 开始 / 继续下载；已缓存的自动跳过，所以"下次接着下"就是再点一次 */
    fun bulkDownload(total: Int) {
        if (total <= 0 || bulkRunning) return
        bulkTotal = total
        bulkDone = countCached(total)
        bulkFailed = 0
        bulkCancel = false
        bulkPause = false
        bulkPaused = false
        bulkRunning = true
        bulkNote = null

        Thread {
            val next = java.util.concurrent.atomic.AtomicInteger(1)
            val failed = java.util.concurrent.atomic.AtomicInteger(0)
            val got = java.util.concurrent.atomic.AtomicInteger(0)
            val workers = (1..3).map {
                Thread {
                    while (true) {
                        if (bulkCancel) break
                        while (bulkPause && !bulkCancel) {
                            try { Thread.sleep(250) } catch (_: InterruptedException) { break }
                        }
                        if (bulkCancel) break
                        val si = next.getAndIncrement()
                        if (si > total) break
                        if (sentCached(si) != null) continue
                        var ok = false
                        for (u in sentUrls(si)) {
                            if (bulkCancel) break
                            if (fetchTo(u, sentFile(si))) { ok = true; break }
                        }
                        if (ok) {
                            got.incrementAndGet()
                            handler.post { bulkDone = (bulkDone + 1).coerceAtMost(total) }
                        } else {
                            failed.incrementAndGet()
                            handler.post { bulkFailed = failed.get() }
                        }
                    }
                }.apply { isDaemon = true }
            }
            workers.forEach { it.start() }
            workers.forEach { runCatching { it.join() } }

            handler.post {
                bulkRunning = false
                bulkPaused = false
                bulkPause = false
                bulkDone = countCached(total)
                bulkFailed = failed.get()
                bulkNote = when {
                    bulkCancel && bulkDone < total -> "已取消，已下好的 ${bulkDone} 条留在手机上，下次点「继续下载」从这里接着来"
                    bulkDone >= total -> null
                    else -> "有 ${total - bulkDone} 条没拉下来（网络或 GitHub 抽风），点「继续下载」会重试这些"
                }
                bulkCancel = false
            }
        }.apply { isDaemon = true }.start()
    }

    fun pauseBulk() {
        if (!bulkRunning) return
        bulkPause = true
        bulkPaused = true
        bulkNote = null
    }

    fun resumeBulk() {
        if (!bulkRunning) return
        bulkPause = false
        bulkPaused = false
    }

    /** 取消这一轮（已下的保留；下次接着下） */
    fun cancelBulk() {
        if (!bulkRunning) return
        bulkCancel = true
        bulkPause = false
        bulkPaused = false
    }

    /** 整章朗读是否在放（给界面显示按钮状态） */
    var chapterPlaying: Boolean = false
        private set

    private fun attr(): AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()

    private fun playChain(urls: List<String>) {
        if (urls.isEmpty()) {
            status = "这段音频拉不下来，检查一下网络"
            return
        }
        play(urls.first(), onFail = { playChain(urls.drop(1)) })
    }

    fun stop() {
        handler.removeCallbacksAndMessages(null)
        runCatching { mp?.release() }
        mp = null
        chapterPlaying = false
    }

    private fun play(url: String, onFail: () -> Unit, markChapter: Boolean = false) {
        stop()
        runCatching {
            val p = MediaPlayer()
            p.setAudioAttributes(attr())
            p.setDataSource(url)
            p.setOnPreparedListener {
                mp = it
                chapterPlaying = markChapter
                it.start()
            }
            p.setOnCompletionListener { chapterPlaying = false }
            p.setOnErrorListener { _, _, _ ->
                runCatching { p.release() }
                mp = null
                chapterPlaying = false
                onFail()
                true
            }
            p.prepareAsync()
        }.onFailure { onFail() }
    }

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    private fun youdao(text: String) =
        "https://dict.youdao.com/dictvoice?type=${if (uk) 1 else 2}&audio=${enc(text)}"

    /** 读单词：有道真人录音 */
    fun word(text: String) {
        if (text.isBlank()) return
        status = null
        play(youdao(text), onFail = { status = "单词音频拉取失败，检查一下网络" })
    }

    /**
     * 读例句：播预先生成的神经音色整句音频（真人质感）。
     * 已缓存 → 直接读本地；未缓存 → 后台预取，同时先连在线地址。
     */
    fun sentence(text: String, si: Int = 0) {
        if (text.isBlank()) return
        status = null
        val local = if (si > 0) sentCached(si) else null
        if (local != null) {
            play(local.absolutePath, onFail = {
                local.delete()
                if (si > 0) playChain(sentUrls(si)) else status = "例句音频损坏，已清理，再点一次试试"
            })
            return
        }
        if (si <= 0) {
            status = "这条例句没有音频"
            return
        }
        prefetch(si)
        playChain(sentUrls(si))
    }

    /** 整章朗读：原项目的整章录音 */
    fun chapter(topic: String) {
        status = null
        play(DataRepository.chapterUrl(topic), onFail = {}, markChapter = true)
    }

    fun release() {
        stop()
        runCatching { sentPool.shutdownNow() }
    }
}

/** 全局唯一的 Speaker（三个 tab 共用一份，缓存/下载进度只有一套） */
object SpeakerHolder {
    @Volatile
    private var inst: Speaker? = null

    fun of(ctx: Context): Speaker = inst ?: synchronized(this) {
        inst ?: Speaker(ctx.applicationContext).also { inst = it }
    }
}
